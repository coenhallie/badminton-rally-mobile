import {
  type ActiveInviteRecord,
  type InviteDeps,
  handleInviteRequest,
  normalizeInviteCode,
} from "./handler.ts";

function assertEquals(actual: unknown, expected: unknown): void {
  const a = JSON.stringify(actual);
  const e = JSON.stringify(expected);
  if (a !== e) {
    throw new Error(`Expected ${e}, got ${a}`);
  }
}

function makeInvite(overrides: Partial<ActiveInviteRecord> = {}): ActiveInviteRecord {
  return {
    id: "inv-1",
    playerId: "player-1",
    coachId: "coach-1",
    playerName: "Marco",
    racketArm: "right",
    coachEmail: "coach@club.nl",
    alreadyLinked: false,
    ...overrides,
  };
}

function makeDeps(overrides: Partial<InviteDeps> = {}): {
  deps: InviteDeps;
  deletedUsers: string[];
  createdUsers: Array<{ email: string; password: string; accountRole: string }>;
  claimedInvites: Array<{ inviteId: string; userId: string }>;
} {
  const deletedUsers: string[] = [];
  const createdUsers: Array<{ email: string; password: string; accountRole: string }> = [];
  const claimedInvites: Array<{ inviteId: string; userId: string }> = [];

  const deps: InviteDeps = {
    checkRateLimit: async () => true,
    findActiveInvite: async (code) => (code === "K7M4QP9R" ? makeInvite() : null),
    createPlayerUser: async (email, password) => {
      createdUsers.push({ email, password, accountRole: "player" });
      return { ok: true, userId: "new-user-1" };
    },
    completeRedemption: async (inviteId, userId) => {
      claimedInvites.push({ inviteId, userId });
      return { ok: true, playerId: "player-1", playerName: "Marco", coachEmail: "coach@club.nl" };
    },
    deleteUser: async (userId) => {
      deletedUsers.push(userId);
    },
    ...overrides,
  };

  return { deps, deletedUsers, createdUsers, claimedInvites };
}

function postJson(body: unknown, headers: Record<string, string> = {}): Request {
  return new Request("https://example.supabase.co/functions/v1/redeem-player-invite", {
    method: "POST",
    headers: { "content-type": "application/json", "x-forwarded-for": "203.0.113.10", ...headers },
    body: JSON.stringify(body),
  });
}

Deno.test("normalizeInviteCode strips hyphens/spaces and qr prefix", () => {
  assertEquals(normalizeInviteCode("k7m4-qp9r"), "K7M4QP9R");
  assertEquals(normalizeInviteCode("volleya-invite:K7M4-QP9R"), "K7M4QP9R");
  assertEquals(normalizeInviteCode("0000-0000"), null); // 0 is excluded from Crockford alphabet
  assertEquals(normalizeInviteCode("SHORT"), null);
});

Deno.test("preview returns player name, racket arm, and coach email without IDs", async () => {
  const { deps } = makeDeps();
  const res = await handleInviteRequest(postJson({ action: "preview", code: "k7m4-qp9r" }), deps);
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body, {
    playerName: "Marco",
    racketArm: "right",
    coachEmail: "coach@club.nl",
  });
});

Deno.test("preview returns identical invalid_or_expired for malformed or unknown codes", async () => {
  const { deps } = makeDeps();
  const r1 = await handleInviteRequest(postJson({ action: "preview", code: "bad" }), deps);
  const r2 = await handleInviteRequest(postJson({ action: "preview", code: "ZZZZZZZZ" }), deps);
  assertEquals(r1.status, 400);
  assertEquals(r2.status, 400);
  assertEquals(await r1.json(), { error: "invalid_or_expired" });
  assertEquals(await r2.json(), { error: "invalid_or_expired" });
});

Deno.test("rate limited requests return 429 before code lookup", async () => {
  let lookedUp = false;
  const { deps } = makeDeps({
    checkRateLimit: async () => false,
    findActiveInvite: async () => {
      lookedUp = true;
      return makeInvite();
    },
  });
  const res = await handleInviteRequest(postJson({ action: "preview", code: "K7M4-QP9R" }), deps);
  assertEquals(res.status, 429);
  assertEquals(await res.json(), { error: "rate_limited" });
  assertEquals(lookedUp, false);
});

Deno.test("redeem creates player account and atomically claims invite", async () => {
  const { deps, createdUsers, claimedInvites, deletedUsers } = makeDeps();
  const res = await handleInviteRequest(
    postJson({
      action: "redeem",
      code: "K7M4-QP9R",
      email: "  Marco@Example.com ",
      password: "strongpassword1",
    }),
    deps,
  );
  assertEquals(res.status, 200);
  assertEquals(await res.json(), {
    playerId: "player-1",
    playerName: "Marco",
    coachEmail: "coach@club.nl",
  });
  assertEquals(createdUsers.length, 1);
  assertEquals(createdUsers[0].email, "marco@example.com");
  assertEquals(claimedInvites, [{ inviteId: "inv-1", userId: "new-user-1" }]);
  assertEquals(deletedUsers, []);
});

Deno.test("redeem rejects short passwords and invalid emails before creating user", async () => {
  const { deps, createdUsers } = makeDeps();
  const r1 = await handleInviteRequest(
    postJson({ action: "redeem", code: "K7M4-QP9R", email: "marco@example.com", password: "short" }),
    deps,
  );
  assertEquals(r1.status, 400);
  assertEquals(await r1.json(), { error: "weak_password" });

  const r2 = await handleInviteRequest(
    postJson({ action: "redeem", code: "K7M4-QP9R", email: "not-an-email", password: "strongpassword1" }),
    deps,
  );
  assertEquals(r2.status, 400);
  assertEquals(await r2.json(), { error: "invalid_email" });
  assertEquals(createdUsers.length, 0);
});

Deno.test("redeem returns 409 email_exists without consuming invite when email already registered", async () => {
  const { deps, claimedInvites, deletedUsers } = makeDeps({
    createPlayerUser: async () => ({ ok: false, error: "email_exists" }),
  });
  const res = await handleInviteRequest(
    postJson({ action: "redeem", code: "K7M4-QP9R", email: "marco@example.com", password: "strongpassword1" }),
    deps,
  );
  assertEquals(res.status, 409);
  assertEquals(await res.json(), { error: "email_exists" });
  assertEquals(claimedInvites.length, 0);
  assertEquals(deletedUsers.length, 0);
});

Deno.test("redeem rolls back newly created auth user when concurrent claim fails", async () => {
  const { deps, deletedUsers } = makeDeps({
    completeRedemption: async () => ({ ok: false, error: "invalid_or_expired" }),
  });
  const res = await handleInviteRequest(
    postJson({ action: "redeem", code: "K7M4-QP9R", email: "marco@example.com", password: "strongpassword1" }),
    deps,
  );
  assertEquals(res.status, 400);
  assertEquals(await res.json(), { error: "invalid_or_expired" });
  assertEquals(deletedUsers, ["new-user-1"]);
});

Deno.test("redeem returns 409 already_linked if player already linked before user creation", async () => {
  const { deps, createdUsers } = makeDeps({
    findActiveInvite: async () => makeInvite({ alreadyLinked: true }),
  });
  const res = await handleInviteRequest(
    postJson({ action: "redeem", code: "K7M4-QP9R", email: "marco@example.com", password: "strongpassword1" }),
    deps,
  );
  assertEquals(res.status, 409);
  assertEquals(await res.json(), { error: "already_linked" });
  assertEquals(createdUsers.length, 0);
});

Deno.test("redeem rolls back newly created auth user when completeRedemption throws", async () => {
  const { deps, deletedUsers } = makeDeps({
    completeRedemption: async () => {
      throw new Error("db timeout");
    },
  });
  const res = await handleInviteRequest(
    postJson({ action: "redeem", code: "K7M4-QP9R", email: "marco@example.com", password: "strongpassword1" }),
    deps,
  );
  assertEquals(res.status, 500);
  assertEquals(await res.json(), { error: "redemption_failed" });
  assertEquals(deletedUsers, ["new-user-1"]);
});

Deno.test("non-POST/OPTIONS methods return 405", async () => {
  const { deps } = makeDeps();
  const res = await handleInviteRequest(
    new Request("https://example.supabase.co/functions/v1/redeem-player-invite", {
      method: "GET",
    }),
    deps,
  );
  assertEquals(res.status, 405);
  assertEquals(await res.json(), { error: "method_not_allowed" });
});

Deno.test("malformed JSON, JSON array, primitive, and unknown action return 400 invalid_request", async () => {
  const { deps } = makeDeps();
  const malformed = new Request("https://example.supabase.co/functions/v1/redeem-player-invite", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: "{not-json",
  });
  const rMalformed = await handleInviteRequest(malformed, deps);
  assertEquals(rMalformed.status, 400);
  assertEquals(await rMalformed.json(), { error: "invalid_request" });

  const rArray = await handleInviteRequest(postJson(["preview"]), deps);
  assertEquals(rArray.status, 400);
  assertEquals(await rArray.json(), { error: "invalid_request" });

  const rPrimitive = await handleInviteRequest(postJson("preview"), deps);
  assertEquals(rPrimitive.status, 400);
  assertEquals(await rPrimitive.json(), { error: "invalid_request" });

  const rAction = await handleInviteRequest(postJson({ action: "delete", code: "K7M4-QP9R" }), deps);
  assertEquals(rAction.status, 400);
  assertEquals(await rAction.json(), { error: "invalid_request" });
});

Deno.test("oversized request bodies (>4096 bytes) are rejected with 413 before rate-limit or DB access", async () => {
  let touched = false;
  const { deps } = makeDeps({
    checkRateLimit: async () => {
      touched = true;
      return true;
    },
    findActiveInvite: async () => {
      touched = true;
      return makeInvite();
    },
  });

  // Streaming body > 4096 bytes without explicit content-length header.
  const hugePayload = { action: "preview", code: "K7M4-QP9R", pad: "a".repeat(4100) };
  const rStream = await handleInviteRequest(postJson(hugePayload), deps);
  assertEquals(rStream.status, 413);
  assertEquals(touched, false);

  // Declared Content-Length > 4096 bytes.
  const rHeader = await handleInviteRequest(
    new Request("https://example.supabase.co/functions/v1/redeem-player-invite", {
      method: "POST",
      headers: { "content-type": "application/json", "content-length": "5000" },
      body: JSON.stringify({ action: "preview", code: "K7M4-QP9R" }),
    }),
    deps,
  );
  assertEquals(rHeader.status, 413);
  assertEquals(touched, false);
});

Deno.test("redeem rejects passwords longer than 128 characters before creating user", async () => {
  const { deps, createdUsers } = makeDeps();
  const res = await handleInviteRequest(
    postJson({
      action: "redeem",
      code: "K7M4-QP9R",
      email: "marco@example.com",
      password: "a".repeat(129),
    }),
    deps,
  );
  assertEquals(res.status, 400);
  assertEquals(createdUsers.length, 0);

  // Boundary: 128-character password is accepted.
  const ok = await handleInviteRequest(
    postJson({
      action: "redeem",
      code: "K7M4-QP9R",
      email: "marco@example.com",
      password: "a".repeat(128),
    }),
    deps,
  );
  assertEquals(ok.status, 200);
  assertEquals(createdUsers.length, 1);
});

Deno.test("per-code rate limit runs after code normalization and blocks before invite lookup", async () => {
  const checkedBuckets: Array<{ key: string; max: number; window: number }> = [];
  let lookedUp = false;
  const { deps } = makeDeps({
    checkRateLimit: async (bucketKey, maxAttempts, windowSeconds) => {
      checkedBuckets.push({ key: bucketKey, max: maxAttempts, window: windowSeconds });
      return !bucketKey.startsWith("code:");
    },
    findActiveInvite: async () => {
      lookedUp = true;
      return makeInvite();
    },
  });

  const res = await handleInviteRequest(
    postJson({ action: "preview", code: "volleya-invite:k7m4-qp9r" }),
    deps,
  );
  assertEquals(res.status, 429);
  assertEquals(await res.json(), { error: "rate_limited" });
  assertEquals(lookedUp, false);
  assertEquals(checkedBuckets.length, 2);
  assertEquals(checkedBuckets[0].key.startsWith("ip:"), true);
  assertEquals(checkedBuckets[1].key.startsWith("code:"), true);
  assertEquals(checkedBuckets[1].max, 20);
  assertEquals(checkedBuckets[1].window, 900);
});

Deno.test("responses never emit wildcard Access-Control-Allow-Origin and respect explicit ALLOWED_ORIGIN", async () => {
  const { deps } = makeDeps();
  Deno.env.delete("ALLOWED_ORIGIN");
  const rDefault = await handleInviteRequest(postJson({ action: "preview", code: "K7M4-QP9R" }), deps);
  assertEquals(rDefault.headers.get("access-control-allow-origin"), null);

  Deno.env.set("ALLOWED_ORIGIN", "*");
  try {
    const rWildcard = await handleInviteRequest(postJson({ action: "preview", code: "K7M4-QP9R" }), deps);
    assertEquals(rWildcard.headers.get("access-control-allow-origin"), null);

    Deno.env.set("ALLOWED_ORIGIN", "https://app.volleya.com");
    const rExplicit = await handleInviteRequest(postJson({ action: "preview", code: "K7M4-QP9R" }), deps);
    assertEquals(rExplicit.headers.get("access-control-allow-origin"), "https://app.volleya.com");
  } finally {
    Deno.env.delete("ALLOWED_ORIGIN");
  }
});
