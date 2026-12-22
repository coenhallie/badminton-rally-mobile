-- Security and reliability audit hardening:
-- 1. Backfill explicit account_role='coach' on existing coach auth.users rows
--    and tighten is_coach_account() to reject unknown non-empty roles.
-- 2. Add invite_rate_limits(window_start) index and fix NULL argument check
--    in check_invite_rate_limit().
-- 3. Fix redeem_player_invite_authenticated() rate-limit rollback by returning
--    error_code instead of raising on expected domain failures, and align
--    players -> player_invites lock order in both redemption RPCs.
-- 4. Harden share_match() against unverified/deleted accounts and non-coach
--    callers; add is_coach_account() guards to coach-only RPCs; revoke anon
--    execute on legacy RPCs; revoke execute on all public trigger functions;
--    standardize search_path across legacy functions.
-- 5. Revoke direct authenticated UPDATE on videos(status, error, progress) and
--    replace with guarded reset_video_for_reanalysis(uuid) RPC.
-- 6. Preserve drill_session_logs history when logged_by_user_id is deleted
--    (nullable + ON DELETE SET NULL + FK index).
-- 7. Guard poses_frame_count integer cast in get_cloud_pose_artifact().

------------------------------------------------------------------
-- 1. Coach account_role backfill & hardened is_coach_account()
------------------------------------------------------------------

update auth.users
   set raw_app_meta_data = coalesce(raw_app_meta_data, '{}'::jsonb) || '{"account_role": "coach"}'::jsonb
 where coalesce(raw_app_meta_data ->> 'account_role', '') = '';

-- Allows explicit 'coach' and legacy/omitted account_role claims (existing live
-- coach JWTs before token refresh), while rejecting 'player' and any unknown
-- non-empty role value.
create or replace function public.is_coach_account()
returns boolean
language sql
stable
set search_path = pg_catalog, public
as $$
    select coalesce(nullif(auth.jwt() -> 'app_metadata' ->> 'account_role', ''), 'coach') = 'coach';
$$;

revoke all    on function public.is_coach_account() from public, anon;
grant execute on function public.is_coach_account() to authenticated;

------------------------------------------------------------------
-- 2. invite_rate_limits index & NULL-safe check_invite_rate_limit()
------------------------------------------------------------------

create index if not exists invite_rate_limits_window_start_idx
    on public.invite_rate_limits (window_start);

create or replace function public.check_invite_rate_limit(
    p_bucket_key     text,
    p_max_attempts   int default 20,
    p_window_seconds int default 900
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
    v_now   timestamptz := now();
    v_count int;
begin
    if coalesce(btrim(p_bucket_key), '') = ''
       or coalesce(p_max_attempts, 0) <= 0
       or coalesce(p_window_seconds, 0) <= 0 then
        raise exception 'invalid_rate_limit_args' using errcode = '22023';
    end if;

    -- Keep the small rate-limit table bounded by pruning stale buckets.
    delete from public.invite_rate_limits
     where window_start < v_now - interval '1 day';

    insert into public.invite_rate_limits (bucket_key, window_start, attempt_count)
    values (p_bucket_key, v_now, 1)
    on conflict (bucket_key) do update
       set window_start  = case
                               when public.invite_rate_limits.window_start
                                    + make_interval(secs => p_window_seconds) <= v_now
                               then v_now
                               else public.invite_rate_limits.window_start
                           end,
           attempt_count = case
                               when public.invite_rate_limits.window_start
                                    + make_interval(secs => p_window_seconds) <= v_now
                               then 1
                               else public.invite_rate_limits.attempt_count + 1
                           end
    returning attempt_count into v_count;

    return v_count <= p_max_attempts;
end;
$$;

revoke all    on function public.check_invite_rate_limit(text, int, int) from public, anon, authenticated;
grant execute on function public.check_invite_rate_limit(text, int, int) to service_role;

------------------------------------------------------------------
-- 3. Invite redemption RPCs: commit rate limits & consistent lock order
------------------------------------------------------------------

-- Dropped and recreated because error_code is added to the return table so
-- domain failures return normally and commit the check_invite_rate_limit write.
drop function if exists public.redeem_player_invite_authenticated(text);

create function public.redeem_player_invite_authenticated(p_code text)
returns table (
    player_id   uuid,
    player_name text,
    racket_arm  text,
    coach_email text,
    error_code  text
)
language plpgsql
security definer
set search_path = pg_catalog, public, auth
as $$
declare
    v_norm      text;
    v_player_id uuid;
    v_invite    record;
    v_player    record;
    v_coach     text;
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;

    if not public.check_invite_rate_limit('uid:' || auth.uid()::text, 20, 900) then
        return query select null::uuid, null::text, null::text, null::text, 'rate_limited'::text;
        return;
    end if;

    v_norm := upper(regexp_replace(coalesce(p_code, ''), '[^A-Za-z0-9]', '', 'g'));
    if v_norm !~ '^[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{8}$' then
        return query select null::uuid, null::text, null::text, null::text, 'invalid_or_expired'::text;
        return;
    end if;

    -- Unlocked probe for player_id so we lock players -> player_invites in the
    -- same order as create_player_invite(), avoiding lock-order deadlocks.
    select pi.player_id
      into v_player_id
      from public.player_invites pi
     where pi.code = v_norm
       and pi.redeemed_at is null
       and pi.revoked_at is null
       and pi.expires_at > now();

    if not found then
        return query select null::uuid, null::text, null::text, null::text, 'invalid_or_expired'::text;
        return;
    end if;

    select p.id, p.name, p.racket_arm
      into v_player
      from public.players p
     where p.id = v_player_id
       for update;

    if not found then
        return query select null::uuid, null::text, null::text, null::text, 'invalid_or_expired'::text;
        return;
    end if;

    select pi.*
      into v_invite
      from public.player_invites pi
     where pi.code = v_norm
       and pi.player_id = v_player_id
       and pi.redeemed_at is null
       and pi.revoked_at is null
       and pi.expires_at > now()
       for update;

    if not found then
        return query select null::uuid, null::text, null::text, null::text, 'invalid_or_expired'::text;
        return;
    end if;

    if v_invite.coach_id = auth.uid() then
        return query select null::uuid, null::text, null::text, null::text, 'cannot_invite_self'::text;
        return;
    end if;

    if exists (select 1 from public.player_logins pl where pl.player_id = v_invite.player_id) then
        return query select null::uuid, null::text, null::text, null::text, 'already_linked'::text;
        return;
    end if;

    select coalesce(u.email, '')
      into v_coach
      from auth.users u
     where u.id = v_invite.coach_id;

    insert into public.player_logins (player_id, user_id)
    values (v_invite.player_id, auth.uid());

    update public.player_invites
       set redeemed_at = now(),
           redeemed_by = auth.uid()
     where id = v_invite.id;

    return query select v_player.id, v_player.name, v_player.racket_arm, v_coach, null::text;
end;
$$;

revoke all    on function public.redeem_player_invite_authenticated(text) from public, anon;
grant execute on function public.redeem_player_invite_authenticated(text) to authenticated;

create or replace function public.complete_player_invite_redemption(
    p_invite_id uuid,
    p_user_id   uuid
)
returns table (
    player_id   uuid,
    player_name text,
    coach_email text
)
language plpgsql
security definer
set search_path = pg_catalog, public, auth
as $$
declare
    v_player_id uuid;
    v_invite    record;
    v_player    record;
    v_coach     text;
begin
    if coalesce(current_setting('request.jwt.claim.role', true), '') in ('anon', 'authenticated') then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    -- Unlocked probe for player_id so we lock players -> player_invites in the
    -- same order as create_player_invite(), avoiding lock-order deadlocks.
    select pi.player_id
      into v_player_id
      from public.player_invites pi
     where pi.id = p_invite_id
       and pi.redeemed_at is null
       and pi.revoked_at is null
       and pi.expires_at > now();

    if not found then
        raise exception 'invalid_or_expired' using errcode = 'P0006';
    end if;

    select p.id, p.name
      into v_player
      from public.players p
     where p.id = v_player_id
       for update;

    if not found then
        raise exception 'invalid_or_expired' using errcode = 'P0006';
    end if;

    select pi.*
      into v_invite
      from public.player_invites pi
     where pi.id = p_invite_id
       and pi.player_id = v_player_id
       and pi.redeemed_at is null
       and pi.revoked_at is null
       and pi.expires_at > now()
       for update;

    if not found then
        raise exception 'invalid_or_expired' using errcode = 'P0006';
    end if;

    if v_invite.coach_id = p_user_id then
        raise exception 'cannot_invite_self' using errcode = 'P0004';
    end if;

    if exists (select 1 from public.player_logins pl where pl.player_id = v_invite.player_id) then
        raise exception 'already_linked' using errcode = 'P0005';
    end if;

    select coalesce(u.email, '')
      into v_coach
      from auth.users u
     where u.id = v_invite.coach_id;

    insert into public.player_logins (player_id, user_id)
    values (v_invite.player_id, p_user_id);

    update public.player_invites
       set redeemed_at = now(),
           redeemed_by = p_user_id
     where id = v_invite.id;

    return query select v_player.id, v_player.name, v_coach;
end;
$$;

revoke all    on function public.complete_player_invite_redemption(uuid, uuid) from public, anon, authenticated;
grant execute on function public.complete_player_invite_redemption(uuid, uuid) to service_role;

------------------------------------------------------------------
-- 4. Share/invite RPC hardening, search_path, and privilege hygiene
------------------------------------------------------------------

create or replace function public.share_match(p_video_id uuid, p_email text)
returns uuid
language plpgsql
security definer
set search_path = pg_catalog, public, auth
as $$
declare
    v_user uuid;
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;
    if not public.is_coach_account() then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;
    if not exists (
        select 1 from public.videos
         where id = p_video_id and owner_id = auth.uid()
    ) or not exists (
        select 1 from public.rally_clips
         where video_id = p_video_id and owner_id = auth.uid()
    ) then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;

    -- Exclude soft-deleted users and pre-confirmed invite-created accounts whose
    -- email ownership has never been verified.
    select u.id
      into v_user
      from auth.users u
     where lower(u.email) = lower(trim(p_email))
       and u.deleted_at is null
       and coalesce(u.raw_app_meta_data ->> 'email_verified_by_owner', 'true') <> 'false'
     order by u.created_at asc
     limit 1;

    if v_user is null then
        raise exception 'no_such_user' using errcode = 'P0003';
    end if;
    if v_user = auth.uid() then
        raise exception 'cannot_share_with_self' using errcode = 'P0004';
    end if;

    insert into public.match_shares (video_id, shared_with_user_id, granted_by)
    values (p_video_id, v_user, auth.uid())
    on conflict (video_id, shared_with_user_id) do nothing;

    return v_user;
end;
$$;

revoke all    on function public.share_match(uuid, text) from public, anon;
grant execute on function public.share_match(uuid, text) to authenticated;

create or replace function public.unshare_match(p_video_id uuid, p_user_id uuid)
returns void
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;
    if not public.is_coach_account() then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;
    delete from public.match_shares
     where video_id = p_video_id
       and shared_with_user_id = p_user_id
       and granted_by = auth.uid();
end;
$$;

revoke all    on function public.unshare_match(uuid, uuid) from public, anon;
grant execute on function public.unshare_match(uuid, uuid) to authenticated;

create or replace function public.list_match_shares(p_video_id uuid)
returns table (shared_with_user_id uuid, email text, created_at timestamptz)
language sql
security definer
set search_path = pg_catalog, public, auth
as $$
    select ms.shared_with_user_id, u.email, ms.created_at
      from public.match_shares ms
      join auth.users u on u.id = ms.shared_with_user_id
     where ms.video_id = p_video_id
       and ms.granted_by = auth.uid()
     order by ms.created_at desc
$$;

revoke all    on function public.list_match_shares(uuid) from public, anon;
grant execute on function public.list_match_shares(uuid) to authenticated;

create or replace function public.list_received_match_shares()
returns table (video_id uuid, sharer_email text, shared_at timestamptz)
language sql
security definer
set search_path = pg_catalog, public, auth
as $$
    select ms.video_id, u.email, ms.created_at
      from public.match_shares ms
      join auth.users u on u.id = ms.granted_by
     where ms.shared_with_user_id = auth.uid()
$$;

revoke all    on function public.list_received_match_shares() from public, anon;
grant execute on function public.list_received_match_shares() to authenticated;

create or replace function public.leave_shared_match(p_video_id uuid)
returns void
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;
    delete from public.match_shares
     where video_id = p_video_id
       and shared_with_user_id = auth.uid();
end;
$$;

revoke all    on function public.leave_shared_match(uuid) from public, anon;
grant execute on function public.leave_shared_match(uuid) to authenticated;

create or replace function public.revoke_player_invite(p_player_id uuid)
returns void
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;
    if not public.is_coach_account() then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;
    perform 1 from public.players p
      where p.id = p_player_id and p.owner_id = auth.uid()
      for update;
    if not found then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;

    update public.player_invites
       set revoked_at = now()
     where player_id = p_player_id
       and coach_id = auth.uid()
       and redeemed_at is null
       and revoked_at is null;
end;
$$;

revoke all    on function public.revoke_player_invite(uuid) from public, anon;
grant execute on function public.revoke_player_invite(uuid) to authenticated;

create or replace function public.unlink_player_login(p_player_id uuid)
returns void
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;
    if not public.is_coach_account() then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;
    perform 1 from public.players p
      where p.id = p_player_id and p.owner_id = auth.uid()
      for update;
    if not found then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;

    delete from public.player_logins
     where player_id = p_player_id;

    update public.player_invites
       set revoked_at = now()
     where player_id = p_player_id
       and redeemed_at is null
       and revoked_at is null;
end;
$$;

revoke all    on function public.unlink_player_login(uuid) from public, anon;
grant execute on function public.unlink_player_login(uuid) to authenticated;

-- Standardize search_path on remaining trigger functions.
alter function public.check_match_players_owner()
    set search_path = pg_catalog, public;
alter function public.forget_player_on_delete()
    set search_path = pg_catalog, public;

-- Revoke direct EXECUTE on all public trigger functions (explicitly for mobile
-- triggers and dynamically for any base-schema triggers in public).
revoke all on function
    public.seed_annotation_labels(),
    public.unbind_score_log_on_video_delete(),
    public.touch_score_logs_updated_at(),
    public.touch_players_updated_at(),
    public.check_match_players_owner(),
    public.forget_player_on_delete(),
    public.check_score_log_video_owner()
    from public, anon, authenticated;

do $$
declare
    v_fn regprocedure;
begin
    for v_fn in
        select p.oid::regprocedure
          from pg_catalog.pg_proc p
          join pg_catalog.pg_namespace n on n.oid = p.pronamespace
         where n.nspname = 'public'
           and p.prorettype = 'pg_catalog.trigger'::regtype
           and not exists (
               select 1 from pg_catalog.pg_depend d
                where d.objid = p.oid
                  and d.deptype = 'e'
           )
    loop
        execute format('revoke all on function %s from public, anon, authenticated', v_fn);
    end loop;
end $$;

------------------------------------------------------------------
-- 5. Replace direct videos(status, error, progress) UPDATE with RPC
------------------------------------------------------------------

revoke update (status, error, progress) on public.videos from authenticated;

create or replace function public.reset_video_for_reanalysis(p_video_id uuid)
returns void
language plpgsql
security definer
set search_path = pg_catalog, public
as $$
declare
    v_status text;
begin
    if auth.uid() is null then
        raise exception 'unauthenticated' using errcode = 'P0001';
    end if;
    if not public.is_coach_account() then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;

    select v.status
      into v_status
      from public.videos v
     where v.id = p_video_id
       and v.owner_id = auth.uid()
       for update;

    if not found then
        raise exception 'not_owner' using errcode = 'P0002';
    end if;

    if v_status is null or not (
        v_status = 'uploaded'
        or starts_with(v_status, 'failed')
        or (
            v_status = 'phase1_complete'
            and not exists (
                select 1
                  from public.rally_clips rc
                 where rc.video_id = p_video_id
            )
        )
    ) then
        raise exception 'invalid_state' using errcode = 'P0008';
    end if;

    update public.videos
       set status = 'uploaded',
           error = null,
           progress = null
     where id = p_video_id
       and owner_id = auth.uid();
end;
$$;

revoke all    on function public.reset_video_for_reanalysis(uuid) from public, anon;
grant execute on function public.reset_video_for_reanalysis(uuid) to authenticated;

------------------------------------------------------------------
-- 6. Preserve drill_session_logs when a logger's auth user is deleted
------------------------------------------------------------------

alter table public.drill_session_logs
    alter column logged_by_user_id drop not null;

do $$
declare
    v_con text;
begin
    for v_con in
        select c.conname
          from pg_catalog.pg_constraint c
          join pg_catalog.pg_attribute a
            on a.attrelid = c.conrelid
           and a.attnum = any (c.conkey)
         where c.conrelid = 'public.drill_session_logs'::regclass
           and c.contype = 'f'
           and a.attname = 'logged_by_user_id'
    loop
        execute format('alter table public.drill_session_logs drop constraint %I', v_con);
    end loop;
end $$;

alter table public.drill_session_logs
    add constraint drill_session_logs_logged_by_user_id_fkey
    foreign key (logged_by_user_id) references auth.users(id) on delete set null;

create index if not exists drill_session_logs_logged_by_user_idx
    on public.drill_session_logs (logged_by_user_id);

------------------------------------------------------------------
-- 7. Guard poses_frame_count cast in get_cloud_pose_artifact()
------------------------------------------------------------------

create or replace function public.get_cloud_pose_artifact(p_video_id uuid)
returns table (
    poses_artifact_path    text,
    poses_frame_count      int,
    manual_court_keypoints jsonb
)
language sql
security definer
set search_path = pg_catalog, public
as $$
    select v.results_meta ->> 'poses_artifact_path',
           case
               when (v.results_meta ->> 'poses_frame_count') ~ '^[0-9]{1,9}$'
               then (v.results_meta ->> 'poses_frame_count')::int
               else 0
           end,
           v.manual_court_keypoints
      from public.videos v
     where v.id = p_video_id
       and (v.owner_id = auth.uid() or public.is_linked_player_on_video(v.id))
       and coalesce(v.results_meta ->> 'poses_artifact_path', '') <> ''
       and v.manual_court_keypoints is not null;
$$;

revoke all    on function public.get_cloud_pose_artifact(uuid) from public, anon;
grant execute on function public.get_cloud_pose_artifact(uuid) to authenticated;
