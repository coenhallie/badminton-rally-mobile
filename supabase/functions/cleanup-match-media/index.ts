import { createClient } from "@supabase/supabase-js";
import { type CleanupStore, handleCleanup } from "./handler.ts";

const admin = createClient(
  Deno.env.get("SUPABASE_URL")!,
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  { auth: { persistSession: false, autoRefreshToken: false } },
);

const store: CleanupStore = {
  async claim() {
    const { data, error } = await admin.rpc("claim_match_cleanup");
    if (error) throw error;
    return data?.[0] ?? null;
  },
  async remove(bucket, paths) {
    const { error } = await admin.storage.from(bucket).remove(paths);
    if (error) throw error;
  },
  async finish(jobId, attempt) {
    const { data, error } = await admin.rpc("finish_match_cleanup", {
      p_job_id: jobId,
      p_attempt: attempt,
    });
    if (error) throw error;
    return data === true;
  },
};

Deno.serve((request) =>
  handleCleanup(request, Deno.env.get("MATCH_CLEANUP_SECRET"), store)
);
