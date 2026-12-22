const MIN_SECRET_LENGTH = 32;
const MAX_JOBS_PER_RUN = 8;
const MAX_BATCH_SIZE = 500;
const RUN_BUDGET_MS = 40_000;
const ALLOWED_BUCKETS = new Set(["videos", "clips", "thumbnails", "results"]);
const CONTROL_CHAR_RE = /[\x00-\x1f\x7f]/;

export interface CleanupJob {
  job_id: string;
  video_id: string;
  attempt: number;
  objects: { bucket: string; path: string }[];
}

export interface CleanupStore {
  claim(): Promise<CleanupJob | null>;
  remove(bucket: string, paths: string[]): Promise<void>;
  finish(jobId: string, attempt: number): Promise<boolean>;
}

async function timingSafeEqual(a: string, b: string): Promise<boolean> {
  const enc = new TextEncoder();
  const [hashA, hashB] = await Promise.all([
    crypto.subtle.digest("SHA-256", enc.encode(a)),
    crypto.subtle.digest("SHA-256", enc.encode(b)),
  ]);
  const bytesA = new Uint8Array(hashA);
  const bytesB = new Uint8Array(hashB);
  let diff = 0;
  for (let i = 0; i < bytesA.length; i++) {
    diff |= bytesA[i] ^ bytesB[i];
  }
  return diff === 0;
}

function isValidCleanupObject(
  obj: unknown,
): obj is { bucket: string; path: string } {
  if (!obj || typeof obj !== "object") return false;
  const { bucket, path } = obj as { bucket?: unknown; path?: unknown };
  if (typeof bucket !== "string" || !ALLOWED_BUCKETS.has(bucket)) return false;
  if (typeof path !== "string" || path.length === 0) return false;
  if (path.startsWith("/") || path.includes("..") || path.includes("\\")) {
    return false;
  }
  if (CONTROL_CHAR_RE.test(path)) return false;
  return true;
}

export async function handleCleanup(
  request: Request,
  secret: string | undefined,
  store: CleanupStore,
  now: () => number = Date.now,
): Promise<Response> {
  if (request.method !== "POST") return new Response(null, { status: 405 });
  const token = request.headers.get("x-cleanup-token");
  if (!secret || secret.length < MIN_SECRET_LENGTH || !token) {
    return new Response(null, { status: 401 });
  }
  if (!(await timingSafeEqual(token, secret))) {
    return new Response(null, { status: 401 });
  }

  let completed = 0, failed = 0;
  const deadline = now() + RUN_BUDGET_MS;
  // Only the DB supplies paths. A caller cannot choose a bucket or a match.
  while (completed + failed < MAX_JOBS_PER_RUN && now() < deadline) {
    let job: CleanupJob | null;
    try {
      job = await store.claim();
    } catch (err) {
      console.error("Failed to claim match media cleanup job", {
        error: err instanceof Error ? err.message : String(err),
      });
      failed++;
      break;
    }
    if (!job) break;
    try {
      if (!Array.isArray(job.objects)) {
        throw new Error("Invalid cleanup manifest: objects must be an array");
      }
      const groups = new Map<string, string[]>();
      for (const obj of job.objects) {
        if (!isValidCleanupObject(obj)) {
          const rawBucket = obj && typeof obj === "object"
            ? String((obj as Record<string, unknown>).bucket)
            : typeof obj;
          throw new Error(
            `Rejected invalid cleanup object entry (bucket=${rawBucket})`,
          );
        }
        let list = groups.get(obj.bucket);
        if (!list) {
          list = [];
          groups.set(obj.bucket, list);
        }
        list.push(obj.path);
      }
      for (const [bucket, paths] of groups) {
        for (let i = 0; i < paths.length; i += MAX_BATCH_SIZE) {
          if (now() >= deadline) {
            throw new Error("Cleanup deadline exceeded during batch removal");
          }
          await store.remove(bucket, paths.slice(i, i + MAX_BATCH_SIZE));
        }
      }
      if (await store.finish(job.job_id, job.attempt)) completed++;
      else {
        console.error("Match media cleanup finish not acknowledged", {
          jobId: job.job_id,
          videoId: job.video_id,
          attempt: job.attempt,
        });
        failed++;
      }
    } catch (err) {
      console.error("Failed to process match media cleanup job", {
        jobId: job.job_id,
        videoId: job.video_id,
        attempt: job.attempt,
        error: err instanceof Error ? err.message : String(err),
      });
      // No acknowledgement. Another invocation can retry after the lease.
      failed++;
    }
  }
  if (failed) {
    console.error("Retrying match media cleanup after lease expiry", {
      failed,
    });
  }
  return Response.json({ completed, failed }, { status: failed ? 503 : 200 });
}
