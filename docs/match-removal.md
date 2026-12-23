# Volleya match removal

Deleting an owned match commits the database changes and the media manifest together. Players leaving a share still call `leave_shared_match`. They do not enqueue storage changes. Score log behavior is unchanged.

## Rollout order

If cleanup is already scheduled, unschedule the previous job before switching to `volleya-match-media-cleanup`. Rename the two existing Vault entries to the names in step 2 and keep their values. The worker can continue using its current secret.

1. Apply [the database migration](../supabase/migrations/20261215000000_match_media_cleanup.sql) to the target Supabase project. It keeps the existing RPC for older clients. New clients require the two-argument RPC and fail safely against an earlier schema.
2. Create a random credential of at least 32 characters dedicated to this worker. Set it as the Edge Function secret `MATCH_CLEANUP_SECRET` and the Vault secret `volleya_cleanup_token`. Store the HTTPS project root in Vault as `volleya_project_url`. Keep both credentials out of mobile builds and source control. The worker uses the server's built-in Supabase credentials. The scheduler never sends a service-role key.
3. Deploy `cleanup-match-media` with [the function configuration](../supabase/config.toml). It checks the dedicated scheduler token. The request body cannot choose which files to delete.
4. Enable Supabase Cron and pg_net. Run [the schedule SQL](../supabase/ops/schedule_match_cleanup.sql) as the database admin. It checks once per minute and calls the worker only when work is due. See [Supabase's scheduling guide](https://supabase.com/docs/guides/functions/schedule-functions).
5. In staging, remove a disposable test match and verify that only its media disappear. Confirm the matching queue record has a finish time and an empty manifest. Verify a second owner's match and a shared viewer's access to their remaining matches. Then release the mobile build.

## Failure behavior

- A failed transaction leaves the match and its files intact. A restrictive Storage policy prevents older clients from removing active media first.
- Cleanup is asynchronous. Storage may retain objects while the worker retries. The worker processes up to eight matches per call and uses the [Storage API](https://supabase.com/docs/guides/storage/management/delete-objects) in batches of 500. Clips, thumbnails and results must be under the match's owner and video directory. The original uses the shared mobile and web upload format `{owner}/{video}.mp4`. iPhones write the video id in capitals, so paths are compared in small letters ([migration](../supabase/migrations/20261222000000_match_cleanup_capital_ids.sql)). Inspect any other naming schemes before rollout.
- The worker acknowledges only after the database verifies the manifest is gone. A crash or partial failure leaves the job available for another attempt after five minutes. A late worker cannot acknowledge a newer attempt. Completed jobs keep only a retry receipt, purged on subsequent claims after seven days.
- Monitor the oldest pending job and repeated attempts. Inspect function logs, Cron history and credentials if they increase. To pause processing, unschedule `volleya-match-media-cleanup`. Keep the database queue intact. Re-run the scheduling script to resume.

```sql
select count(*) as pending, min(created_at) as oldest, max(attempts) as max_attempts
from private.match_media_cleanup
where finished_at is null;
```

## Local verification

Run `bash supabase/tests/run.sh` with Docker and the sibling backend migrations available. Run `deno test supabase/functions/cleanup-match-media/handler_test.ts` for the worker and `./gradlew :shared:jvmTest` for the client. The SQL tests run in a temporary database and use a Storage fixture.
