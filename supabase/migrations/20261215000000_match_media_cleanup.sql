-- Transactional match removal. Only the worker may remove committed media.
create schema if not exists private;
create table if not exists private.match_media_cleanup (
    job_id uuid primary key default gen_random_uuid(),
    video_id uuid not null,
    owner_id uuid not null,
    objects jsonb not null,
    created_at timestamptz not null default now(),
    available_at timestamptz not null default now(),
    attempts integer not null default 0,
    finished_at timestamptz
);
revoke all on private.match_media_cleanup from public, anon, authenticated;
alter table private.match_media_cleanup enable row level security;
create index if not exists match_cleanup_video_owner_idx
    on private.match_media_cleanup (video_id, owner_id);
create index if not exists match_cleanup_due
    on private.match_media_cleanup (available_at)
    where finished_at is null;

-- Older clients still attempt Storage DELETE before calling the one-argument
-- RPC. Protect active matches even if another permissive owner policy exists.
drop policy if exists "keep active match media" on storage.objects;
create policy "keep active match media" on storage.objects as restrictive
for delete to authenticated using (
    bucket_id not in ('videos','clips','thumbnails','results')
    or not exists (
        select 1 from public.videos v
        where v.owner_id = (select auth.uid())
          and (v.storage_path = storage.objects.name or
               starts_with(storage.objects.name, v.owner_id::text || '/' || v.id::text || '/'))
    )
);

-- The required second parameter makes a new client fail safely against an
-- older deployment which would delete rows without capturing a manifest.
create or replace function public.delete_match(p_video_id uuid, p_queue_media boolean)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    caller uuid := auth.uid();
    original text;
    folder text := caller::text || '/' || p_video_id::text || '/';
begin
    if caller is null then raise exception 'unauthenticated' using errcode = 'P0001'; end if;
    if not public.is_coach_account() then raise exception 'not_owner' using errcode = 'P0002'; end if;
    if p_queue_media is not true then raise exception 'media cleanup is required'; end if;

    select storage_path into original from public.videos
     where id = p_video_id and owner_id = caller for update;
    if not found then
        -- A response lost after commit should still let the app remove its local copy.
        if exists (select 1 from private.match_media_cleanup
                   where video_id = p_video_id and owner_id = caller) then return; end if;
        raise exception 'not_owner' using errcode = 'P0002';
    end if;

    -- Only take paths in this owner's match. The original is a sibling of the
    -- match directory. Both uploaders use {owner}/{video}.mp4. A bucket scan
    -- also finds nested results and files left by earlier analyses.
    with media(bucket, path) as (
        select 'videos', original
        where original = caller::text || '/' || p_video_id::text || '.mp4'
        union
        select files.bucket, files.path
          from public.rally_clips c
          cross join lateral (values ('clips', c.clip_storage_path),
                                     ('thumbnails', c.thumbnail_storage_path)) files(bucket, path)
         where c.video_id = p_video_id
           and c.owner_id = caller
           and files.path is not null
           and starts_with(files.path, folder)
           and position('..' in files.path) = 0
           and position('\' in files.path) = 0
        union
        select o.bucket_id, o.name from storage.objects o
         where o.bucket_id in ('results','clips','thumbnails')
           and starts_with(o.name, folder)
           and position('..' in o.name) = 0
           and position('\' in o.name) = 0
    )
    insert into private.match_media_cleanup(video_id, owner_id, objects)
    select p_video_id, caller, coalesce(jsonb_agg(to_jsonb(media)), '[]'::jsonb)
      from media;

    delete from public.rally_annotations where clip_id in
        (select id from public.rally_clips where video_id = p_video_id);
    delete from public.rally_clips where video_id = p_video_id;
    delete from public.match_shares where video_id = p_video_id;
    delete from public.videos where id = p_video_id;
end $$;

create or replace function public.delete_match(p_video_id uuid)
returns void language sql security invoker set search_path = ''
as $$ select public.delete_match(p_video_id, true) $$;

revoke all on function public.delete_match(uuid, boolean), public.delete_match(uuid) from public, anon;
grant execute on function public.delete_match(uuid, boolean), public.delete_match(uuid) to authenticated;

-- A crashed worker loses its lease with exponential backoff (starting at 5 min,
-- capped at 1 day, dead-lettered after 20 attempts). Returning the array as one
-- JSON value keeps even a very large match independent of PostgREST max_rows.
drop function if exists public.claim_match_cleanup();
create function public.claim_match_cleanup()
returns table(job_id uuid, video_id uuid, attempt integer, objects jsonb)
language plpgsql security definer set search_path = ''
as $$
begin
    delete from private.match_media_cleanup q where q.finished_at < now() - interval '7 days';
    return query
    with due as (
        select q.job_id from private.match_media_cleanup q
        where q.finished_at is null
          and q.available_at <= now()
          and q.attempts < 20
          and not exists (
              select 1 from public.videos v
               where v.id = q.video_id and v.owner_id = q.owner_id
          )
        order by q.available_at, q.job_id limit 1 for update skip locked
    )
    update private.match_media_cleanup q
       set attempts = q.attempts + 1,
           available_at = now() + least(
               interval '1 day',
               interval '5 minutes' * power(2, least(q.attempts, 8))
           )
      from due where q.job_id = due.job_id
    returning q.job_id, q.video_id, q.attempts, q.objects;
end $$;

-- Verify against the Storage catalog. A partial success or a stale worker
-- must never acknowledge a job. Retain just a short-lived receipt for retries.
drop function if exists public.finish_match_cleanup(uuid, integer);
create function public.finish_match_cleanup(p_job_id uuid, p_attempt integer)
returns boolean language plpgsql security definer set search_path = ''
as $$
begin
    update private.match_media_cleanup q
       set finished_at = now(), objects = '[]'::jsonb
     where q.job_id = p_job_id and q.attempts = p_attempt and q.finished_at is null
       and not exists (
           select 1 from jsonb_to_recordset(q.objects) as item(bucket text, path text)
             join storage.objects o on o.bucket_id = item.bucket and o.name = item.path
       );
    return found;
end $$;

revoke all on function public.claim_match_cleanup(), public.finish_match_cleanup(uuid, integer)
    from public, anon, authenticated;
grant execute on function public.claim_match_cleanup(), public.finish_match_cleanup(uuid, integer)
    to service_role;
