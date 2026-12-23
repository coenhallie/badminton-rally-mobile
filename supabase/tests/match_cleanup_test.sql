-- Local, disposable Postgres only. Simulate Storage API effects on the test stub.
\set ON_ERROR_STOP on
begin;
\set owner 'aaaaaaaa-0000-0000-0000-000000000001'
\set other 'bbbbbbbb-0000-0000-0000-000000000002'
\set video '11111111-0000-0000-0000-000000000001'
\set folder :owner '/' :video '/'
insert into auth.users(id, email) values (:'owner','owner@test.local'), (:'other','other@test.local');
insert into public.videos(id, owner_id, filename, size, storage_path, status)
values (:'video', :'owner', 'x.mp4', 1, :'owner' || '/' || :'video' || '.mp4', 'completed');
insert into public.match_shares(video_id, shared_with_user_id, granted_by)
values (:'video', :'other', :'owner');
insert into public.rally_clips(video_id, owner_id, rally_index, start_timestamp, end_timestamp,
                               duration_seconds, clip_storage_path, thumbnail_storage_path)
select :'video', :'owner', n, 0, 1, 1, :'folder' || n || '.mp4',
       case when n = 1 then :'folder' || 'first.jpg' end from generate_series(1,1001) n;
-- Path traversal and backslash paths must be excluded from the queued manifest.
insert into public.rally_clips(video_id, owner_id, rally_index, start_timestamp, end_timestamp,
                               duration_seconds, clip_storage_path, thumbnail_storage_path)
values (:'video', :'owner', 1002, 0, 1, 1, :'folder' || '../escape.mp4', :'folder' || 'bad\thumb.jpg');
insert into storage.objects(bucket_id, name)
values ('results', :'folder' || 'nested/poses.raw'), ('results', :'folder' || 'results.json'),
       ('results', :'other' || '/' || :'video' || '/other.raw'),
       ('results', :'owner' || '/another-match/keep.raw'),
       ('clips', :'folder' || '1.mp4'), ('videos', :'owner' || '/' || :'video' || '.mp4');

create function pg_temp.check_ok(ok boolean, message text) returns void language plpgsql as $$
begin
    if ok is not true then raise exception '%', message; end if;
end $$;

set local role authenticated;
-- Recipient cannot delete match.
select set_config('request.jwt.claim.sub', :'other', true);
select set_config('request.jwt.claims', json_build_object('sub', :'other')::text, true);
do $$ begin
    perform public.delete_match('11111111-0000-0000-0000-000000000001', true);
    raise exception 'recipient deleted the match';
exception when sqlstate 'P0002' then null;
end $$;

-- Player account_role is refused even if matching owner_id (is_coach_account guard).
select set_config('request.jwt.claim.sub', :'owner', true);
select set_config('request.jwt.claims',
                  json_build_object('sub', :'owner', 'app_metadata', json_build_object('account_role', 'player'))::text,
                  true);
do $$ begin
    perform public.delete_match('11111111-0000-0000-0000-000000000001', true);
    raise exception 'player account deleted the match';
exception when sqlstate 'P0002' then null;
end $$;

-- Switch to coach claims for owner.
select set_config('request.jwt.claim.sub', :'owner', true);
select set_config('request.jwt.claims', json_build_object('sub', :'owner')::text, true);
-- An older mobile client tries to delete objects first.
delete from storage.objects where bucket_id in ('videos','clips','results') and name like :'owner' || '/%';
reset role;
select pg_temp.check_ok((select count(*) from storage.objects where name like :'folder' || '%') = 3,
                        'legacy client removed live match media');
select pg_temp.check_ok(exists(select from storage.objects where bucket_id = 'videos'), 'original missing');
select pg_temp.check_ok(not has_function_privilege('authenticated','public.claim_match_cleanup()', 'EXECUTE'),
                        'claim must be worker-only');

-- A failure after enqueue must roll the entire deletion back.
create function pg_temp.reject_removal() returns trigger language plpgsql as $$
begin raise exception 'simulated interruption' using errcode='ZX101'; end $$;
create trigger reject_removal before delete on public.videos for each row execute function pg_temp.reject_removal();
set local role authenticated;
do $$ begin
    perform public.delete_match('11111111-0000-0000-0000-000000000001', true);
    raise exception 'expected rollback';
exception when sqlstate 'ZX101' then null;
end $$;
reset role;
select pg_temp.check_ok((select count(*) from public.rally_clips where video_id=:'video')=1002,
                        'clips lost on rollback');
select pg_temp.check_ok(not exists(select from private.match_media_cleanup), 'queue survived rollback');
drop trigger reject_removal on public.videos;

set local role authenticated;
select public.delete_match(:'video', true);
-- A lost response is safe to retry, including via the legacy RPC.
select public.delete_match(:'video');
reset role;
select pg_temp.check_ok(not exists(select from public.videos where id=:'video'), 'video survived');
select pg_temp.check_ok(not exists(select from public.match_shares where video_id=:'video'), 'share survived');
select pg_temp.check_ok(not exists(select from public.rally_clips where video_id=:'video'), 'clips survived');
select pg_temp.check_ok((select count(*) from private.match_media_cleanup)=1, 'duplicate cleanup');

set local role service_role;
select * from public.claim_match_cleanup() \gset job_
select pg_temp.check_ok(:'job_video_id'::uuid = :'video'::uuid, 'claimed wrong video_id');
select pg_temp.check_ok(jsonb_array_length(:'job_objects'::jsonb)=1005, 'incomplete or out-of-scope manifest');
select pg_temp.check_ok(not exists(select from jsonb_array_elements(:'job_objects'::jsonb) item
       where item->>'path' not like :'owner' || '/' || :'video' || '%'
          or position('..' in item->>'path') > 0
          or position('\' in item->>'path') > 0), 'foreign or traversal path queued');
select pg_temp.check_ok(not exists(select from public.claim_match_cleanup()), 'double claim');
select pg_temp.check_ok(not public.finish_match_cleanup(:'job_job_id', 1), 'acknowledged incomplete cleanup');
reset role;

-- Expired lease after a partial failure, followed by a successful retry with exponential backoff.
update private.match_media_cleanup set available_at = now() - interval '1 second' where job_id = :'job_job_id';
set local role service_role;
select * from public.claim_match_cleanup() \gset retry_
select pg_temp.check_ok(:'retry_job_id'::uuid = :'job_job_id'::uuid and :retry_attempt = 2, 'retry not claimed');
reset role;
select pg_temp.check_ok(
    (select available_at > now() + interval '9 minutes' from private.match_media_cleanup where job_id = :'job_job_id'),
    'exponential backoff not applied on retry');
delete from storage.objects where name like :'owner' || '/' || :'video' || '%';
set local role service_role;
select pg_temp.check_ok(not public.finish_match_cleanup(:'job_job_id', 1), 'stale worker acknowledged retry');
select pg_temp.check_ok(public.finish_match_cleanup(:'job_job_id', :retry_attempt), 'cleanup not confirmed');
select pg_temp.check_ok(not exists(select from public.claim_match_cleanup()), 'completed job returned');
reset role;
select pg_temp.check_ok((select objects = '[]'::jsonb from private.match_media_cleanup where job_id = :'job_job_id'),
                        'paths kept after cleanup');

-- Surrogate job_id allows reusing the same video_id after an earlier deletion
-- while its finished receipt is still retained in private.match_media_cleanup.
insert into public.videos(id, owner_id, filename, size, storage_path, status)
values (:'video', :'owner', 'reupload.mp4', 1, :'owner' || '/' || :'video' || '.mp4', 'completed');
insert into storage.objects(bucket_id, name)
values ('videos', :'owner' || '/' || :'video' || '.mp4');

set local role authenticated;
select set_config('request.jwt.claim.sub', :'owner', true);
select set_config('request.jwt.claims', json_build_object('sub', :'owner')::text, true);
select public.delete_match(:'video', true);
reset role;

select pg_temp.check_ok((select count(*) from private.match_media_cleanup where video_id = :'video') = 2,
                        'reused video_id did not enqueue second cleanup job');
set local role service_role;
select * from public.claim_match_cleanup() \gset reuse_
select pg_temp.check_ok(:'reuse_job_id'::uuid <> :'job_job_id'::uuid and :'reuse_video_id'::uuid = :'video'::uuid,
                        'reused video_id job did not get distinct job_id');
reset role;
delete from storage.objects where name = :'owner' || '/' || :'video' || '.mp4';
set local role service_role;
select pg_temp.check_ok(public.finish_match_cleanup(:'reuse_job_id', :reuse_attempt),
                        'reused video_id cleanup not confirmed');
reset role;

-- iPhones name their files after the id in capitals; the column is a uuid and
-- reads back in small letters. They are the same match, for the guard and the queue.
\set iphone 'abcdef00-0000-0000-0000-00000000000a'
select upper(:'iphone') as "IPHONE" \gset
\set capitals :owner '/' :IPHONE
insert into public.videos(id, owner_id, filename, size, storage_path, status)
values (:'iphone', :'owner', 'ios.mp4', 1, :'capitals' || '.mp4', 'completed');
insert into public.rally_clips(video_id, owner_id, rally_index, start_timestamp, end_timestamp,
                               duration_seconds, clip_storage_path, thumbnail_storage_path)
values (:'iphone', :'owner', 1, 0, 1, 1, :'capitals' || '/1.mp4', :'capitals' || '/1.jpg');
insert into storage.objects(bucket_id, name)
values ('videos', :'capitals' || '.mp4'), ('clips', :'capitals' || '/1.mp4'),
       ('results', :'capitals' || '/results.json');
set local role authenticated;
delete from storage.objects where name like :'capitals' || '%';
reset role;
select pg_temp.check_ok((select count(*) from storage.objects where name like :'capitals' || '%') = 3,
                        'an iPhone match lost its files while it was still there');
set local role authenticated;
select public.delete_match(:'iphone', true);
reset role;
select pg_temp.check_ok(
    (select array_agg(item->>'path' order by item->>'path') from private.match_media_cleanup q,
            jsonb_array_elements(q.objects) item where q.video_id = :'iphone')
    = array(select unnest(array[:'capitals' || '.mp4', :'capitals' || '/1.jpg', :'capitals' || '/1.mp4',
                                :'capitals' || '/results.json']) order by 1),
    'files of an iPhone match were left out of the cleanup');
update private.match_media_cleanup set finished_at = now() where video_id = :'iphone';

-- Dead-letter bound: jobs with attempts >= 20 are never re-claimed.
insert into private.match_media_cleanup(video_id, owner_id, objects, attempts, available_at)
values ('22222222-0000-0000-0000-000000000009', :'owner', '[]'::jsonb, 20, now() - interval '1 minute');
set local role service_role;
select pg_temp.check_ok(not exists(select from public.claim_match_cleanup()),
                        'dead-lettered job (attempts >= 20) was claimed');
reset role;

rollback;
