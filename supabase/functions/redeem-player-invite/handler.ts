const INVITE_CODE_RE = /^[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{8}$/;
const QR_PREFIX = "volleya-invite:";
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const MIN_PASSWORD_LENGTH = 8;
const MAX_PASSWORD_LENGTH = 128;
const MAX_BODY_BYTES = 4096;

export function buildCorsHeaders(allowedOrigin?: string): Record<string, string> {
  const origin = (allowedOrigin ?? Deno.env.get("ALLOWED_ORIGIN") ?? "").trim();
  if (!origin || origin === "*") {
    return {};
  }
  return {
    "access-control-allow-origin": origin,
    "access-control-allow-headers": "authorization, x-client-info, apikey, content-type",
    "access-control-allow-methods": "POST, OPTIONS",
    "vary": "Origin",
  };
}

export interface ActiveInviteRecord {
  id: string;
  playerId: string;
  coachId: string;
  playerName: string;
  racketArm: "left" | "right" | null;
  coachEmail: string;
  alreadyLinked: boolean;
}

export type CreateUserResult =
  | { ok: true; userId: string }
  | { ok: false; error: "email_exists" | "weak_password" | "invalid_email" | "unknown" };

export type CompleteRedemptionResult =
  | { ok: true; playerId: string; playerName: string; coachEmail: string }
  | { ok: false; error: "invalid_or_expired" | "already_linked" | "cannot_invite_self" };

export interface InviteDeps {
  checkRateLimit(bucketKey: string, maxAttempts: number, windowSeconds: number): Promise<boolean>;
  findActiveInvite(normalizedCode: string): Promise<ActiveInviteRecord | null>;
  createPlayerUser(email: string, password: string): Promise<CreateUserResult>;
  completeRedemption(inviteId: string, userId: string): Promise<CompleteRedemptionResult>;
  deleteUser(userId: string): Promise<void>;
}

/**
 * Strips whitespace, hyphens, and optional `volleya-invite:` prefix, uppercases,
 * and checks the 8-character Crockford alphabet. Returns null when invalid.
 */
export function normalizeInviteCode(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  let trimmed = raw.trim();
  if (trimmed.toLowerCase().startsWith(QR_PREFIX)) {
    trimmed = trimmed.slice(QR_PREFIX.length);
  }
  const cleaned = trimmed.replace(/[^A-Za-z0-9]/g, "").toUpperCase();
  return INVITE_CODE_RE.test(cleaned) ? cleaned : null;
}

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...buildCorsHeaders(),
      "cache-control": "no-store",
      "content-type": "application/json; charset=utf-8",
    },
  });
}

async function readJsonWithLimit(
  req: Request,
  maxBytes: number,
): Promise<
  | { ok: true; value: Record<string, unknown> }
  | { ok: false; status: 400 | 413; error: string }
> {
  const contentLength = req.headers.get("content-length");
  if (contentLength !== null) {
    const declared = Number(contentLength);
    if (Number.isFinite(declared) && declared > maxBytes) {
      return { ok: false, status: 413, error: "payload_too_large" };
    }
  }

  if (!req.body) {
    return { ok: false, status: 400, error: "invalid_request" };
  }

  const reader = req.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value) {
        total += value.byteLength;
        if (total > maxBytes) {
          await reader.cancel();
          return { ok: false, status: 413, error: "payload_too_large" };
        }
        chunks.push(value);
      }
    }
  } catch {
    return { ok: false, status: 400, error: "invalid_request" };
  }

  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(new TextDecoder().decode(merged));
  } catch {
    return { ok: false, status: 400, error: "invalid_request" };
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    return { ok: false, status: 400, error: "invalid_request" };
  }
  return { ok: true, value: parsed as Record<string, unknown> };
}

async function sha256Hex(input: string): Promise<string> {
  const bytes = new TextEncoder().encode(input);
  const hash = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(hash))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

function clientIp(req: Request): string {
  const cf = req.headers.get("cf-connecting-ip");
  if (cf && cf.trim().length > 0) return cf.trim();
  const realIp = req.headers.get("x-real-ip");
  if (realIp && realIp.trim().length > 0) return realIp.trim();
  const xff = req.headers.get("x-forwarded-for");
  if (xff && xff.trim().length > 0) {
    const parts = xff.split(",").map((s) => s.trim()).filter(Boolean);
    if (parts.length > 0) return parts[parts.length - 1];
  }
  return "unknown";
}

export async function handleInviteRequest(req: Request, deps: InviteDeps): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: buildCorsHeaders() });
  }
  if (req.method !== "POST") {
    return jsonResponse(405, { error: "method_not_allowed" });
  }

  const bodyResult = await readJsonWithLimit(req, MAX_BODY_BYTES);
  if (!bodyResult.ok) {
    return jsonResponse(bodyResult.status, { error: bodyResult.error });
  }
  const payload = bodyResult.value;

  const action = payload.action;
  if (action !== "preview" && action !== "redeem") {
    return jsonResponse(400, { error: "invalid_request" });
  }

  const ipBucketKey = `ip:${await sha256Hex(clientIp(req))}`;
  const ipAllowed = await deps.checkRateLimit(ipBucketKey, 20, 900);
  if (!ipAllowed) {
    return jsonResponse(429, { error: "rate_limited" });
  }

  const normalizedCode = normalizeInviteCode(payload.code);
  if (!normalizedCode) {
    return jsonResponse(400, { error: "invalid_or_expired" });
  }

  const codeBucketKey = `code:${await sha256Hex(normalizedCode)}`;
  const codeAllowed = await deps.checkRateLimit(codeBucketKey, 20, 900);
  if (!codeAllowed) {
    return jsonResponse(429, { error: "rate_limited" });
  }

  const invite = await deps.findActiveInvite(normalizedCode);
  if (!invite) {
    return jsonResponse(400, { error: "invalid_or_expired" });
  }
  if (invite.alreadyLinked) {
    return jsonResponse(409, { error: "already_linked" });
  }

  if (action === "preview") {
    return jsonResponse(200, {
      playerName: invite.playerName,
      racketArm: invite.racketArm,
      coachEmail: invite.coachEmail,
    });
  }

  // action === "redeem"
  const rawEmail = typeof payload.email === "string" ? payload.email.trim().toLowerCase() : "";
  const password = typeof payload.password === "string" ? payload.password : "";

  if (!EMAIL_RE.test(rawEmail) || rawEmail.length > 254) {
    return jsonResponse(400, { error: "invalid_email" });
  }
  if (password.length < MIN_PASSWORD_LENGTH) {
    return jsonResponse(400, { error: "weak_password" });
  }
  if (password.length > MAX_PASSWORD_LENGTH) {
    return jsonResponse(400, { error: "invalid_request" });
  }

  const created = await deps.createPlayerUser(rawEmail, password);
  if (!created.ok) {
    if (created.error === "email_exists") {
      return jsonResponse(409, { error: "email_exists" });
    }
    if (created.error === "weak_password" || created.error === "invalid_email") {
      return jsonResponse(400, { error: created.error });
    }
    return jsonResponse(500, { error: "user_creation_failed" });
  }

  let claimed: CompleteRedemptionResult;
  try {
    claimed = await deps.completeRedemption(invite.id, created.userId);
  } catch (err) {
    console.error("completeRedemption threw:", err);
    try {
      await deps.deleteUser(created.userId);
    } catch (cleanupErr) {
      console.error("rollback deleteUser failed:", cleanupErr);
    }
    return jsonResponse(500, { error: "redemption_failed" });
  }

  if (!claimed.ok) {
    // Roll back newly created auth user so no orphan account is left behind.
    try {
      await deps.deleteUser(created.userId);
    } catch (cleanupErr) {
      console.error("rollback deleteUser failed:", cleanupErr);
    }
    const status = claimed.error === "already_linked" ? 409 : 400;
    return jsonResponse(status, { error: claimed.error });
  }

  return jsonResponse(200, {
    playerId: claimed.playerId,
    playerName: claimed.playerName,
    coachEmail: claimed.coachEmail,
  });
}
