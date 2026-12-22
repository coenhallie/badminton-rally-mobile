-- Run after the migration, function deployment and Vault setup. Run as the
-- project database admin. Re-running replaces this named schedule.
begin;
do $setup$
begin
    if not exists (select from vault.decrypted_secrets
                   where name = 'volleya_project_url' and decrypted_secret like 'https://%')
       or not exists (select from vault.decrypted_secrets
                      where name = 'volleya_cleanup_token' and length(decrypted_secret) >= 32) then
        raise exception 'Configure volleya_project_url and volleya_cleanup_token in Vault first';
    end if;
end $setup$;

select cron.schedule('volleya-match-media-cleanup', '* * * * *', $job$
    select net.http_post(
        url := rtrim((select decrypted_secret from vault.decrypted_secrets
                      where name = 'volleya_project_url'), '/') || '/functions/v1/cleanup-match-media',
        headers := jsonb_build_object(
            'Content-Type', 'application/json',
            'x-cleanup-token', (select decrypted_secret from vault.decrypted_secrets
                                where name = 'volleya_cleanup_token')
        ),
        body := '{}'::jsonb,
        timeout_milliseconds := 50000
    )
    where exists (
        select 1 from private.match_media_cleanup q
         where q.finished_at is null
           and q.available_at <= now()
           and q.attempts < 20
           and not exists (
               select 1 from public.videos v
                where v.id = q.video_id and v.owner_id = q.owner_id
           )
    );
$job$);
commit;
