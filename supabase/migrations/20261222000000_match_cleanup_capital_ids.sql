-- iPhones name an upload after its id in capitals, and the worker names the
-- clips, thumbnails and results after the same spelling. videos.id is a uuid and
-- reads back in small letters, so 20261215000000 recognised none of those files:
-- deleting such a match queued an empty manifest and left them in Storage for
-- good, and the guard on live media did not cover its clips. Paths are now
-- compared in small letters, and queued as they are spelled.
drop policy if exists "keep active match media" on storage.objects;
create policy "keep active match media" on storage.objects as restrictive
for delete to authenticated using (
    bucket_id not in ('videos','clips','thumbnails','results')
    or not exists (
        select 1 from public.videos v
        where v.owner_id = (select auth.uid())
          and (v.storage_path = storage.objects.name or
               starts_with(lower(storage.objects.name), v.owner_id::text || '/' || v.id::text || '/'))
    )
);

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
    -- match directory. Every uploader uses {owner}/{video}.mp4, iPhones with the
    -- id in capitals. A bucket scan also finds nested results and files left by
    -- earlier analyses.
    with media(bucket, path) as (
        select 'videos', original
        where lower(original) = caller::text || '/' || p_video_id::text || '.mp4'
        union
        select files.bucket, files.path
          from public.rally_clips c
          cross join lateral (values ('clips', c.clip_storage_path),
                                     ('thumbnails', c.thumbnail_storage_path)) files(bucket, path)
         where c.video_id = p_video_id
           and c.owner_id = caller
           and files.path is not null
           and starts_with(lower(files.path), folder)
           and position('..' in files.path) = 0
           and position('\' in files.path) = 0
        union
        select o.bucket_id, o.name from storage.objects o
         where o.bucket_id in ('results','clips','thumbnails')
           and starts_with(lower(o.name), folder)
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
