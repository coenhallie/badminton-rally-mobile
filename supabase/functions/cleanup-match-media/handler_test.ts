import {
  type CleanupJob,
  type CleanupStore,
  handleCleanup,
} from "./handler.ts";

function check(ok: boolean, why: string) {
  if (!ok) throw new Error(why);
}

const secret = "local-test-credential-0123456789abcdef";
const request = (method = "POST", token: string | null = secret) =>
  new Request("http://localhost/cleanup", {
    method,
    headers: token === null ? {} : { "x-cleanup-token": token },
  });

function setup(overrides: Partial<CleanupJob> = {}) {
  const job: CleanupJob = {
    job_id: "job-1",
    video_id: "video",
    attempt: 1,
    objects: [
      ...Array.from(
        { length: 1001 },
        (_, i) => ({ bucket: "clips", path: "owner/video/" + i }),
      ),
      { bucket: "thumbnails", path: "owner/video/first.jpg" },
      { bucket: "results", path: "owner/video/nested/poses.raw" },
      { bucket: "videos", path: "owner/video.mp4" },
    ],
    ...overrides,
  };
  const pending = new Set(job.objects.map((o) => o.bucket + "/" + o.path));
  let due = true, done = false;
  let removeCalls = 0;
  const store: CleanupStore = {
    claim() {
      if (!due) return Promise.resolve(null);
      due = false;
      return Promise.resolve(job);
    },
    remove(bucket, paths) {
      removeCalls++;
      if (paths.length > 1000) throw new Error("batch too large");
      for (const path of paths) pending.delete(bucket + "/" + path);
      return Promise.resolve();
    },
    finish(jobId, attempt) {
      if (jobId !== job.job_id || attempt !== job.attempt || pending.size) {
        return Promise.resolve(false);
      }
      done = true;
      return Promise.resolve(true);
    },
  };
  return {
    job,
    store,
    pending,
    done: () => done,
    removeCalls: () => removeCalls,
    retry: () => {
      due = true;
      job.attempt++;
    },
  };
}

Deno.test("rejects non-POST methods with 405 before claiming work", async () => {
  const state = setup();
  const r = await handleCleanup(request("GET"), secret, state.store);
  check(
    r.status === 405 && (await state.store.claim()) !== null,
    "non-POST request was not rejected with 405",
  );
});

Deno.test("refuses a request without the scheduler credential before claiming work", async () => {
  const state = setup();
  const r = await handleCleanup(request("POST", null), secret, state.store);
  check(
    r.status === 401 && (await state.store.claim()) !== null,
    "invalid caller touched queue",
  );
});

Deno.test("refuses a configured secret shorter than 32 characters even if token matches", async () => {
  const shortSecret = "too-short-secret-12345678901234"; // 31 chars
  const state = setup();
  const r = await handleCleanup(
    request("POST", shortSecret),
    shortSecret,
    state.store,
  );
  check(
    r.status === 401 && (await state.store.claim()) !== null,
    "short secret was accepted",
  );
});

Deno.test("refuses wrong tokens of same and different lengths before claiming work", async () => {
  const state = setup();
  const wrongSameLen = "local-test-credential-0123456789abcde0";
  const r1 = await handleCleanup(
    request("POST", wrongSameLen),
    secret,
    state.store,
  );
  const r2 = await handleCleanup(
    request("POST", "wrong"),
    secret,
    state.store,
  );
  check(
    r1.status === 401 && r2.status === 401 &&
      (await state.store.claim()) !== null,
    "wrong token touched queue",
  );
});

Deno.test("cleans all four buckets in bounded batches", async () => {
  const state = setup();
  const r = await handleCleanup(request(), secret, state.store);
  check(r.ok && state.done() && state.pending.size === 0, "incomplete match");
});

Deno.test("partial failure keeps the lease retryable and missing objects are harmless", async () => {
  const state = setup();
  const remove = state.store.remove;
  let count = 0;
  state.store.remove = async (bucket, paths) => {
    if (++count === 2) throw new Error("temporary outage");
    await remove(bucket, paths);
  };
  const first = await handleCleanup(request(), secret, state.store);
  check(
    !first.ok && !state.done() && state.pending.size > 0 &&
      state.pending.size < 1004,
    "lost failed job",
  );
  state.retry();
  const retry = await handleCleanup(request(), secret, state.store);
  check(retry.ok && state.done() && state.pending.size === 0, "retry failed");
});

Deno.test("incomplete acknowledgement is reported for retry", async () => {
  const state = setup();
  state.store.finish = () => Promise.resolve(false);
  const r = await handleCleanup(request(), secret, state.store);
  check(
    !r.ok && !state.done() && state.pending.size === 0,
    "stale or partial cleanup reported success",
  );
});

Deno.test("an empty queue completes without work", async () => {
  const state = setup();
  state.store.claim = () => Promise.resolve(null);
  const r = await handleCleanup(request(), secret, state.store);
  check(
    r.ok && !state.done() && state.pending.size === 1004,
    "empty queue had side effects",
  );
});

Deno.test("rejects invalid buckets without calling remove or finish", async () => {
  const state = setup({
    objects: [
      { bucket: "clips", path: "owner/video/1.mp4" },
      { bucket: "avatars", path: "owner/video/pic.jpg" },
    ],
  });
  const r = await handleCleanup(request(), secret, state.store);
  const body = await r.json();
  check(
    r.status === 503 && body.completed === 0 && body.failed === 1 &&
      state.removeCalls() === 0 && !state.done(),
    `invalid bucket was not rejected cleanly: status=${r.status}, removeCalls=${state.removeCalls()}`,
  );
});

Deno.test("rejects path traversal, leading slash, empty path, backslash, and control chars before remove", async () => {
  const badPaths = [
    "",
    "/owner/video/1.mp4",
    "owner/video/../other/1.mp4",
    "owner/video\\1.mp4",
    "owner/video/1\x00.mp4",
    "owner/video/1\n.mp4",
    "owner/video/1\x7f.mp4",
  ];
  for (const badPath of badPaths) {
    const state = setup({
      objects: [
        { bucket: "clips", path: "owner/video/valid.mp4" },
        { bucket: "clips", path: badPath },
      ],
    });
    const r = await handleCleanup(request(), secret, state.store);
    check(
      r.status === 503 && state.removeCalls() === 0 && !state.done(),
      `bad path ${JSON.stringify(badPath)} was not rejected before remove`,
    );
  }
});

Deno.test("stops inside the 500-object batch loop when deadline is exceeded", async () => {
  let fakeNow = 1_000_000;
  const state = setup();
  const origRemove = state.store.remove;
  state.store.remove = async (bucket, paths) => {
    await origRemove(bucket, paths);
    // Advance past the 40s deadline right after the first 500-item batch.
    fakeNow += 41_000;
  };
  const r = await handleCleanup(
    request(),
    secret,
    state.store,
    () => fakeNow,
  );
  const body = await r.json();
  check(
    r.status === 503 && body.completed === 0 && body.failed === 1 &&
      state.removeCalls() === 1 && !state.done(),
    `expected deadline stop after 1 batch: status=${r.status}, calls=${state.removeCalls()}`,
  );
});

Deno.test("caps work at 8 jobs per invocation", async () => {
  let claimed = 0;
  let finished = 0;
  const store: CleanupStore = {
    claim() {
      if (claimed >= 10) return Promise.resolve(null);
      claimed++;
      return Promise.resolve({
        job_id: `job-${claimed}`,
        video_id: `video-${claimed}`,
        attempt: 1,
        objects: [{ bucket: "videos", path: `owner/video-${claimed}.mp4` }],
      });
    },
    remove() {
      return Promise.resolve();
    },
    finish() {
      finished++;
      return Promise.resolve(true);
    },
  };
  const r = await handleCleanup(request(), secret, store);
  const body = await r.json();
  check(
    r.status === 200 && body.completed === 8 && body.failed === 0 &&
      claimed === 8 && finished === 8,
    `expected 8-job cap: body=${JSON.stringify(body)}, claimed=${claimed}`,
  );
});

Deno.test("handles store.claim() errors gracefully and stops claiming", async () => {
  let claimCalls = 0;
  const store: CleanupStore = {
    claim() {
      claimCalls++;
      return Promise.reject(new Error("rpc unavailable"));
    },
    remove() {
      return Promise.resolve();
    },
    finish() {
      return Promise.resolve(true);
    },
  };
  const r = await handleCleanup(request(), secret, store);
  const body = await r.json();
  check(
    r.status === 503 && body.completed === 0 && body.failed === 1 &&
      claimCalls === 1,
    `unexpected claim error handling: status=${r.status}, body=${JSON.stringify(body)}`,
  );
});
