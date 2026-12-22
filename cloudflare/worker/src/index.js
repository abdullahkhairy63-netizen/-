import { handleCatalogRoute } from "./catalog_routes.js";
import { handleTelegramRoute } from "./telegram_routes.js";
const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };
const ROLES = new Set(["administrator", "editor", "moderator", "viewer"]);
const PBKDF2_ITERATIONS = 100000;
const SESSION_SECONDS = 8 * 60 * 60;
const MAX_BODY_BYTES = 16 * 1024;

function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), { status, headers: { ...JSON_HEADERS, ...extra } });
}
function b64url(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
function fromB64url(value) {
  const padded = value.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - value.length % 4) % 4);
  const binary = atob(padded);
  return Uint8Array.from(binary, c => c.charCodeAt(0));
}
function equalBytes(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}
async function sha256(value) {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)));
}
async function passwordHash(password, saltBytes) {
  const material = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt: saltBytes, iterations: PBKDF2_ITERATIONS, hash: "SHA-256" },
    material, 256
  );
  return new Uint8Array(bits);
}
async function sign(value, secret) {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(value)));
}
async function issueToken(user, env) {
  const now = Math.floor(Date.now() / 1000);
  const payload = b64url(new TextEncoder().encode(JSON.stringify({
    sub: user.id, ver: user.session_version, iat: now, exp: now + SESSION_SECONDS,
    jti: crypto.randomUUID(),
    owner_key: user.role === "owner" && env.BOOTSTRAP_TOKEN
      ? b64url(await sha256(env.BOOTSTRAP_TOKEN)) : null
  })));
  const signature = b64url(await sign(payload, env.SESSION_SECRET));
  return payload + "." + signature;
}
async function authenticate(request, env) {
  const header = request.headers.get("authorization") || "";
  if (!header.startsWith("Bearer ")) return null;
  const parts = header.slice(7).split(".");
  if (parts.length !== 2) return null;
  const expected = await sign(parts[0], env.SESSION_SECRET);
  let supplied;
  try { supplied = fromB64url(parts[1]); } catch { return null; }
  if (!equalBytes(expected, supplied)) return null;
  let payload;
  try { payload = JSON.parse(new TextDecoder().decode(fromB64url(parts[0]))); } catch { return null; }
  if (!payload.sub || !Number.isInteger(payload.exp) || payload.exp <= Date.now() / 1000) return null;
  if (payload.scope) return null;
  const user = await env.DB.prepare(
    "SELECT id, username, role, active, session_version FROM staff WHERE id = ? LIMIT 1"
  ).bind(payload.sub).first();
  if (!user || user.active !== 1 || user.session_version !== payload.ver) return null;
  if (user.role === "owner") {
    if (!env.BOOTSTRAP_TOKEN || payload.owner_key !== b64url(await sha256(env.BOOTSTRAP_TOKEN))) return null;
  }
  return user;
}
function validUsername(value) {
  return typeof value === "string" && value.length >= 3 && value.length <= 24 && /^[a-zA-Z0-9_.-]+$/.test(value);
}
function validPassword(value) {
  return typeof value === "string" && value.length >= 12 && value.length <= 128;
}
async function readBody(request) {
  const length = Number(request.headers.get("content-length") || 0);
  if (length > MAX_BODY_BYTES) throw new Error("BODY_TOO_LARGE");
  const text = await request.text();
  if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) throw new Error("BODY_TOO_LARGE");
  return JSON.parse(text);
}
function roleAllowed(user, capability) {
  const permissions = {
    owner: ["*"],
    administrator: ["staff.read", "catalog.write", "catalog.manage", "media.request", "media.confirm", "news.write", "comments.moderate", "dashboard.read"],
    editor: ["catalog.write", "catalog.manage", "media.request", "news.write", "dashboard.read"],
    moderator: ["comments.moderate", "dashboard.read"],
    viewer: ["dashboard.read"]
  };
  const list = permissions[user.role] || [];
  return list.includes("*") || list.includes(capability);
}
function corsHeaders(request, env) {
  const origin = request.headers.get("origin");
  const allowed = (env.ALLOWED_ORIGINS || "").split(",").map(x => x.trim()).filter(Boolean);
  const headers = { "vary": "Origin", "access-control-allow-methods": "GET,POST,PATCH,OPTIONS", "access-control-allow-headers": "Authorization,Content-Type,X-Bootstrap-Token" };
  if (origin && allowed.includes(origin)) headers["access-control-allow-origin"] = origin;
  return headers;
}
async function response(request, env, data, status = 200) {
  return json(data, status, corsHeaders(request, env));
}
async function rateLimit(request, env) {
  const ip = request.headers.get("cf-connecting-ip") || "unknown";
  const ipHash = b64url(await sha256(ip));
  const windowStart = Math.floor(Date.now() / 900000) * 900000;
  await env.DB.prepare(
    "INSERT INTO login_attempts (ip_hash, window_start, attempts) VALUES (?, ?, 1) ON CONFLICT(ip_hash, window_start) DO UPDATE SET attempts = attempts + 1"
  ).bind(ipHash, windowStart).run();
  const row = await env.DB.prepare(
    "SELECT attempts FROM login_attempts WHERE ip_hash = ? AND window_start = ?"
  ).bind(ipHash, windowStart).first();
  await env.DB.prepare("DELETE FROM login_attempts WHERE window_start < ?").bind(windowStart - 2 * 60 * 60 * 1000).run();
  return (row?.attempts || 0) <= 8;
}
async function writeAudit(env, actorId, action, entityType, entityId, metadata = {}) {
  await env.DB.prepare(
    "INSERT INTO audit_events (id, actor_staff_id, action, entity_type, entity_id, metadata_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)"
  ).bind(
    crypto.randomUUID(),
    actorId || null,
    action,
    entityType,
    entityId,
    JSON.stringify(metadata),
    new Date().toISOString()
  ).run();
}

async function handle(request, env) {
  if (!env.DB || !env.SESSION_SECRET) return json({ error: "service_not_configured" }, 503);
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method.toUpperCase();

  if (method === "OPTIONS") return new Response(null, { status: 204, headers: corsHeaders(request, env) });

  if (method === "POST" && path === "/v1/telegram/webhook") return handleTelegramRoute(request, env, null);
  if (method === "GET" && path === "/health") return response(request, env, { ok: true, service: "teleconnect-api" });

  if (method === "GET" && (path === "/v1/catalog" || path.startsWith("/v1/catalog/"))) {
    return handleCatalogRoute(request, env, null);
  }

  if (method === "GET" && path === "/v1/telegram/storage") {
    const storage = await env.DB.prepare(
      "SELECT storage_chat_id, storage_invite_link FROM platform_owner WHERE singleton = 1 LIMIT 1"
    ).first();
    if (!storage) return response(request, env, { error: "storage_not_initialized" }, 404);
    return response(request, env, {
      chat_id: storage.storage_chat_id,
      invite_link: storage.storage_invite_link
    });
  }

  if (method === "GET" && path === "/v1/setup/status") {
    const owner = await env.DB.prepare("SELECT staff_id FROM platform_owner WHERE singleton = 1 LIMIT 1").first();
    const legacyOwner = owner ? null : await env.DB.prepare("SELECT id FROM staff WHERE role = 'owner' LIMIT 1").first();
    let telegramBotUsername = env.TELEGRAM_BOT_USERNAME || null;
    if (!telegramBotUsername && env.TELEGRAM_BOT_TOKEN) {
      try {
        const botResponse = await fetch(
          "https://api.telegram.org/bot" + env.TELEGRAM_BOT_TOKEN + "/getMe"
        );
        const botData = await botResponse.json();
        if (botData.ok && botData.result?.is_bot && typeof botData.result.username === "string") {
          telegramBotUsername = botData.result.username;
        }
      } catch { /* Setup remains available; the owner can retry after checking the bot token. */ }
    }
    return response(request, env, {
      owner_initialized: Boolean(owner || legacyOwner),
      owner_setup_available: !owner && !legacyOwner && Boolean(
        env.BOOTSTRAP_TOKEN
      ),
      telegram_bot_username: telegramBotUsername,
      telegram_webhook_ready: Boolean(env.TELEGRAM_WEBHOOK_URL && env.TELEGRAM_WEBHOOK_SECRET)
    });
  }

  if (method === "POST" && path === "/v1/setup/owner") {
    if (!await rateLimit(request, env)) return response(request, env, { error: "too_many_attempts" }, 429);
    // Owner creation depends only on the one-time bootstrap secret.
    // The bot is added to the channel manually after owner setup.
    if (!env.BOOTSTRAP_TOKEN) {
      return response(request, env, { error: "bootstrap_disabled" }, 404);
    }
    const supplied = request.headers.get("x-bootstrap-token") || "";
    const a = await sha256(supplied), b = await sha256(env.BOOTSTRAP_TOKEN);
    if (!equalBytes(a, b)) return response(request, env, { error: "unauthorized" }, 401);
    let body;
    try { body = await readBody(request); } catch { return response(request, env, { error: "invalid_json" }, 400); }
    const invalidFields = [];
    if (!validUsername(body.username)) invalidFields.push("username");
    const telegramUserId = String(body.telegram_user_id || "");
    const storageChatId = String(body.storage_chat_id || "");
    const isDigits = value => value.length >= 5 && value.length <= 16 &&
      [...value].every(character => character >= "0" && character <= "9");
    if (!isDigits(telegramUserId)) invalidFields.push("telegram_user_id");
    if (!storageChatId.startsWith("-100") || !isDigits(storageChatId.slice(4))) invalidFields.push("storage_chat_id");
    const inviteLink = body.storage_invite_link;
    if (typeof inviteLink !== "string" ||
        !(inviteLink.startsWith("https://t.me/+") ||
          inviteLink.startsWith("https://t.me/joinchat/") ||
          inviteLink.startsWith("https://telegram.me/+") ||
          inviteLink.startsWith("https://telegram.me/joinchat/")) ||
        inviteLink.length > 256) invalidFields.push("storage_invite_link");
    if (invalidFields.length) {
      return response(request, env, {
        error: "owner_setup_fields_invalid",
        password_min_length: 12,
        invalid_fields: invalidFields
      }, 400);
    }
    const existing = await env.DB.prepare("SELECT staff_id FROM platform_owner WHERE singleton = 1 LIMIT 1").first();
    const legacyOwner = await env.DB.prepare("SELECT id FROM staff WHERE role = 'owner' LIMIT 1").first();
    if (existing || legacyOwner) return response(request, env, { error: "owner_already_initialized" }, 409);

    // One-time bootstrap is authorized by the deployment secret above.
    // Bot membership is not a prerequisite for registering the owner.
    // The owner credential is the current Cloudflare BOOTSTRAP_TOKEN itself.
    // Store only a derived hash for the required staff schema; login checks the live secret.
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const hash = await passwordHash(env.BOOTSTRAP_TOKEN, salt);
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    try {
      await env.DB.batch([
        env.DB.prepare(
          "INSERT INTO staff (id, username, username_lower, password_hash, password_salt, role, active, session_version, created_at, telegram_user_id) VALUES (?, ?, ?, ?, ?, 'owner', 1, 0, ?, ?)"
        ).bind(id, body.username, body.username.toLowerCase(), b64url(hash), b64url(salt), now, String(body.telegram_user_id)),
        env.DB.prepare(
          "INSERT INTO platform_owner (singleton, staff_id, telegram_user_id, storage_chat_id, storage_invite_link, created_at) VALUES (1, ?, ?, ?, ?, ?)"
        ).bind(id, String(body.telegram_user_id), String(body.storage_chat_id), body.storage_invite_link, now)
      ]);
    } catch {
      return response(request, env, { error: "owner_already_initialized_or_username_unavailable" }, 409);
    }
    // Audit logging is secondary to owner bootstrap. Never report a failed
    // registration after the owner rows have already been committed.
    try {
      await writeAudit(env, id, "staff.owner.initialized", "staff", id, {
        telegram_user_id: String(body.telegram_user_id), storage_chat_id: String(body.storage_chat_id)
      });
    } catch (error) {
      console.error("Owner created but audit logging failed", error instanceof Error ? error.message : "unknown");
    }

    // Return immediately after the owner record is committed. The app activates
    // the webhook after the owner signs in; Telegram availability never delays setup.
    return response(request, env, {
      ok: true,
      message: "owner_initialized",
      bot_activation: "pending"
    }, 201);
  }

  if (method === "POST" && path === "/v1/auth/login") {
    if (!await rateLimit(request, env)) return response(request, env, { error: "too_many_attempts" }, 429);
    let body;
    try { body = await readBody(request); } catch { return response(request, env, { error: "invalid_json" }, 400); }
    if (typeof body.username !== "string" || typeof body.password !== "string") {
      return response(request, env, { error: "credentials_required" }, 400);
    }
    const user = await env.DB.prepare(
      "SELECT id, username, password_hash, password_salt, role, active, session_version, shared_password FROM staff WHERE username_lower = ? LIMIT 1"
    ).bind(body.username.trim().toLowerCase()).first();
    if (!user || user.active !== 1) return response(request, env, { error: "invalid_credentials" }, 401);
    if (user.shared_password === 1) {
      if (!env.STAFF_SHARED_PASSWORD ||
          !equalBytes(await sha256(body.password), await sha256(env.STAFF_SHARED_PASSWORD))) {
        return response(request, env, { error: "invalid_credentials" }, 401);
      }
    } else {
      // The owner starts with the bootstrap token as their initial password,
      // but login must use the stored hash so rotating the deployment secret
      // does not lock the owner out after setup.
      const calculated = await passwordHash(body.password, fromB64url(user.password_salt));
      if (!equalBytes(calculated, fromB64url(user.password_hash))) {
        return response(request, env, { error: "invalid_credentials" }, 401);
      }
    }
    const token = await issueToken(user, env);
    return response(request, env, {
      token, token_type: "Bearer", expires_in: SESSION_SECONDS,
      user: { id: user.id, username: user.username, role: user.role }
    });
  }

  if (method === "POST" && path === "/v1/staff-requests/telegram-challenge") {
    if (!await rateLimit(request, env)) return response(request, env, { error: "too_many_attempts" }, 429);
    if (!env.TELEGRAM_BOT_TOKEN) return response(request, env, { error: "telegram_bot_not_configured" }, 503);
    let botUsername = String(env.TELEGRAM_BOT_USERNAME || "").replace(/^@/, "");
    if (!botUsername) {
      try {
        const botResponse = await fetch("https://api.telegram.org/bot" + env.TELEGRAM_BOT_TOKEN + "/getMe");
        const data = await botResponse.json();
        if (data.ok && data.result?.is_bot) botUsername = String(data.result.username || "");
      } catch { /* Return a safe configuration error below. */ }
    }
    if (!/^[A-Za-z0-9_]{5,32}$/.test(botUsername)) {
      return response(request, env, { error: "telegram_bot_username_unavailable" }, 503);
    }
    const token = b64url(crypto.getRandomValues(new Uint8Array(16)));
    const tokenHash = b64url(await sha256(token));
    const id = crypto.randomUUID();
    const now = new Date();
    const expiresAt = new Date(now.getTime() + 10 * 60 * 1000).toISOString();
    await env.DB.prepare(
      "INSERT INTO telegram_identity_challenges (id, token_hash, purpose, status, created_at, expires_at) VALUES (?, ?, 'staff_request', 'pending', ?, ?)"
    ).bind(id, tokenHash, now.toISOString(), expiresAt).run();
    return response(request, env, {
      challenge_token: token,
      bot_link: "https://t.me/" + botUsername + "?start=staff_" + token,
      expires_in: 600
    }, 201);
  }

  const staffChallengeMatch = path.match(/^\/v1\/staff-requests\/telegram-challenge\/([A-Za-z0-9_-]{20,32})$/);
  if (method === "GET" && staffChallengeMatch) {
    const tokenHash = b64url(await sha256(staffChallengeMatch[1]));
    const challenge = await env.DB.prepare(
      "SELECT status, telegram_username, expires_at FROM telegram_identity_challenges WHERE token_hash = ? AND purpose = 'staff_request' LIMIT 1"
    ).bind(tokenHash).first();
    if (!challenge) return response(request, env, { error: "telegram_challenge_not_found" }, 404);
    if (challenge.status === "pending" && Date.parse(challenge.expires_at) <= Date.now()) {
      await env.DB.prepare("UPDATE telegram_identity_challenges SET status = 'expired' WHERE token_hash = ? AND status = 'pending'").bind(tokenHash).run();
      return response(request, env, { verified: false, status: "expired" });
    }
    return response(request, env, {
      verified: challenge.status === "verified",
      status: challenge.status,
      telegram_username: challenge.telegram_username || null
    });
  }

  if (method === "POST" && path === "/v1/staff-requests") {
    if (!await rateLimit(request, env)) return response(request, env, { error: "too_many_attempts" }, 429);
    let body;
    try { body = await readBody(request); } catch { return response(request, env, { error: "invalid_json" }, 400); }
    if (!validUsername(body.username) || !validPassword(body.password)) {
      return response(request, env, { error: "username_or_password_invalid", password_min_length: 12 }, 400);
    }
    if (typeof body.telegram_challenge_token !== "string") {
      return response(request, env, { error: "telegram_identity_verification_required" }, 400);
    }
    const tokenHash = b64url(await sha256(body.telegram_challenge_token));
    const challenge = await env.DB.prepare(
      "SELECT id, status, telegram_user_id, telegram_username, expires_at FROM telegram_identity_challenges WHERE token_hash = ? AND purpose = 'staff_request' LIMIT 1"
    ).bind(tokenHash).first();
    if (!challenge || challenge.status !== "verified" || Date.parse(challenge.expires_at) <= Date.now() || !challenge.telegram_user_id) {
      return response(request, env, { error: "telegram_identity_not_verified" }, 403);
    }
    const lower = body.username.toLowerCase();
    const taken = await env.DB.prepare("SELECT id FROM staff WHERE username_lower = ? OR telegram_user_id = ? LIMIT 1")
      .bind(lower, challenge.telegram_user_id).first();
    if (taken) return response(request, env, { error: "username_or_telegram_already_registered" }, 409);
    const pending = await env.DB.prepare(
      "SELECT id FROM staff_requests WHERE status = 'pending' AND (username_lower = ? OR telegram_user_id = ?) LIMIT 1"
    ).bind(lower, challenge.telegram_user_id).first();
    if (pending) return response(request, env, { error: "request_already_pending" }, 409);
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const hash = await passwordHash(body.password, salt);
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    try {
      await env.DB.batch([
        env.DB.prepare(
          "INSERT INTO staff_requests (id, username, username_lower, password_hash, password_salt, status, created_at, telegram_user_id, telegram_username) VALUES (?, ?, ?, ?, ?, 'pending', ?, ?, ?)"
        ).bind(id, body.username, lower, b64url(hash), b64url(salt), now, challenge.telegram_user_id, challenge.telegram_username),
        env.DB.prepare(
          "UPDATE telegram_identity_challenges SET status = 'consumed', consumed_at = ? WHERE id = ? AND status = 'verified'"
        ).bind(now, challenge.id)
      ]);
    } catch {
      return response(request, env, { error: "telegram_identity_or_username_already_used" }, 409);
    }
    try { await writeAudit(env, null, "staff.request.created", "staff_request", id, { username: body.username, telegram_username: challenge.telegram_username }); } catch {}
    return response(request, env, { ok: true, status: "pending", message: "request_submitted" }, 201);
  }

  const user = await authenticate(request, env);
  if (!user) return response(request, env, { error: "unauthorized" }, 401);

  if (path.startsWith("/v1/admin/catalog") || path.startsWith("/v1/admin/upload-requests")) {
    return handleCatalogRoute(request, env, user);
  }
  if (path.startsWith("/v1/admin/telegram/")) {
    return handleTelegramRoute(request, env, user);
  }

  if (method === "GET" && path === "/v1/auth/me") {
    return response(request, env, { user: { id: user.id, username: user.username, role: user.role } });
  }
  if (method === "GET" && path === "/v1/admin/staff-requests") {
    if (!roleAllowed(user, "staff.read")) return response(request, env, { error: "forbidden" }, 403);
    const result = await env.DB.prepare(
      "SELECT id, username, telegram_username, status, created_at FROM staff_requests WHERE status = 'pending' ORDER BY created_at ASC LIMIT 20"
    ).all();
    return response(request, env, { items: result.results || [] });
  }
  if (method === "POST" && path.startsWith("/v1/admin/staff-requests/") && path.endsWith("/decision")) {
    if (!["owner", "administrator"].includes(user.role)) return response(request, env, { error: "forbidden" }, 403);
    const id = path.split("/")[4];
    if (!id) return response(request, env, { error: "request_id_required" }, 400);
    let body;
    try { body = await readBody(request); } catch { return response(request, env, { error: "invalid_json" }, 400); }
    const approve = body.approve === true;
    const role = body.role;
    if (approve && (!ROLES.has(role) || role === "administrator")) return response(request, env, { error: "invalid_role" }, 400);
    if (approve && role === "administrator" && user.role === "owner") {
      const currentManager = await env.DB.prepare(
        "SELECT id FROM staff WHERE role = 'administrator' LIMIT 1"
      ).first();
      if (currentManager) return response(request, env, { error: "manager_already_assigned" }, 409);
    }
    const requestRow = await env.DB.prepare(
      "SELECT id, username, username_lower, password_hash, password_salt, status, telegram_user_id, telegram_username FROM staff_requests WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!requestRow || requestRow.status !== "pending") return response(request, env, { error: "request_not_pending" }, 404);
    if (approve) {
      const batch = env.DB.batch([
        env.DB.prepare("INSERT INTO staff (id, username, username_lower, password_hash, password_salt, role, active, session_version, approved_by, created_at, shared_password, telegram_user_id, telegram_username) VALUES (?, ?, ?, ?, ?, ?, 1, 0, ?, ?, 0, ?, ?)")
          .bind(crypto.randomUUID(), requestRow.username, requestRow.username_lower, requestRow.password_hash, requestRow.password_salt, role, user.id, new Date().toISOString(), requestRow.telegram_user_id, requestRow.telegram_username),
        env.DB.prepare("UPDATE staff_requests SET status = 'approved', decided_by = ?, decided_at = ?, password_hash = NULL, password_salt = NULL WHERE id = ? AND status = 'pending'")
          .bind(user.id, new Date().toISOString(), id)
      ]);
      try { await batch; } catch { return response(request, env, { error: "approval_conflict" }, 409); }
      await writeAudit(env, user.id, "staff.request.approved", "staff_request", id, { role });
    } else {
      await env.DB.prepare("UPDATE staff_requests SET status = 'rejected', decided_by = ?, decided_at = ?, password_hash = NULL, password_salt = NULL WHERE id = ? AND status = 'pending'")
        .bind(user.id, new Date().toISOString(), id).run();
      await writeAudit(env, user.id, "staff.request.rejected", "staff_request", id);
    }
    return response(request, env, { ok: true, status: approve ? "approved" : "rejected" });
  }
  if (method === "GET" && path === "/v1/admin/staff") {
    if (!["owner", "administrator"].includes(user.role)) return response(request, env, { error: "forbidden" }, 403);
    const result = await env.DB.prepare(
      "SELECT id, username, role, active, created_at FROM staff ORDER BY created_at DESC LIMIT 100"
    ).all();
    return response(request, env, { items: result.results || [] });
  }
  if (method === "PATCH" && path.startsWith("/v1/admin/staff/")) {
    if (!["owner", "administrator"].includes(user.role)) return response(request, env, { error: "forbidden" }, 403);
    const id = path.split("/")[4];
    let body;
    try { body = await readBody(request); } catch { return response(request, env, { error: "invalid_json" }, 400); }
    const target = await env.DB.prepare("SELECT id, role FROM staff WHERE id = ? LIMIT 1").bind(id).first();
    const selfOwnerPasswordChange = Boolean(target && target.role === "owner" && user.role === "owner" &&
      target.id === user.id && body.password !== undefined && body.role === undefined && body.active === undefined);
    if (!target || (target.role === "owner" && !selfOwnerPasswordChange) ||
        (user.role === "administrator" && target.role === "administrator")) {
      return response(request, env, { error: "staff_not_found_or_protected" }, 404);
    }
    if (body.role !== undefined && (!ROLES.has(body.role) || (body.role === "administrator" && user.role !== "owner"))) return response(request, env, { error: "invalid_role" }, 400);
    if (body.role === "administrator" && user.role === "owner" && target.role !== "administrator") {
      const currentManager = await env.DB.prepare("SELECT id FROM staff WHERE role = 'administrator' LIMIT 1").first();
      if (currentManager && currentManager.id !== id) return response(request, env, { error: "manager_already_assigned" }, 409);
    }
    if (body.active !== undefined && typeof body.active !== "boolean") return response(request, env, { error: "invalid_active_value" }, 400);
    if (body.password !== undefined && (user.role !== "owner" || typeof body.password !== "string" || body.password.length < 12 || body.password.length > 128)) {
      return response(request, env, { error: "password_reset_not_allowed_or_invalid" }, 400);
    }
    if (body.password !== undefined) {
      const salt = crypto.getRandomValues(new Uint8Array(16));
      const hash = await passwordHash(body.password, salt);
      await env.DB.prepare(
        "UPDATE staff SET role = COALESCE(?, role), active = COALESCE(?, active), password_hash = ?, password_salt = ?, shared_password = 0, session_version = session_version + 1 WHERE id = ?"
      ).bind(body.role ?? null, body.active === undefined ? null : (body.active ? 1 : 0), b64url(hash), b64url(salt), id).run();
    } else {
      await env.DB.prepare(
        "UPDATE staff SET role = COALESCE(?, role), active = COALESCE(?, active), session_version = session_version + 1 WHERE id = ?"
      ).bind(body.role ?? null, body.active === undefined ? null : (body.active ? 1 : 0), id).run();
    }
    await writeAudit(env, user.id, body.password !== undefined ? "staff.password_reset" : "staff.updated", "staff", id, { role: body.role, active: body.active });
    return response(request, env, { ok: true, message: body.password !== undefined ? "staff_password_reset_sessions_revoked" : "staff_updated_sessions_revoked" });
  }
  return response(request, env, { error: "not_found" }, 404);
}

export default {
  async fetch(request, env) {
    try {
      return await handle(request, env);
    } catch (error) {
      const message = error instanceof Error ? error.message : "";
      if (message === "BODY_TOO_LARGE") return json({ error: "payload_too_large" }, 413);
      console.error("API request failed", message);
      return json({ error: "internal_error" }, 500);
    }
  }
};
