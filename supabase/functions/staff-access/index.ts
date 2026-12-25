import { createClient } from "npm:@supabase/supabase-js@2";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
});
const encoder = new TextEncoder();
function safeEqual(a: string, b: string): boolean {
  const aa = encoder.encode(a), bb = encoder.encode(b);
  let diff = aa.length ^ bb.length;
  for (let i = 0; i < Math.max(aa.length, bb.length); i++) diff |= (aa[i] ?? 0) ^ (bb[i] ?? 0);
  return diff === 0;
}
const validUsername = (v: unknown): v is string =>
  typeof v === "string" && /^[a-zA-Z0-9_.-]{3,24}$/.test(v);
const validPassword = (v: unknown): v is string => typeof v === "string" && v.length >= 12 && v.length <= 128;
const emailFor = (username: string) => `${username.toLowerCase()}@staff.detectiveconan.app`;

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !serviceKey) return json({ error: "service_not_configured" }, 503);
  const db = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });
  let body: Record<string, unknown>;
  try {
    const raw = await req.text();
    if (encoder.encode(raw).length > 16 * 1024) return json({ error: "payload_too_large" }, 413);
    body = JSON.parse(raw);
  } catch { return json({ error: "invalid_json" }, 400); }
  const action = String(body.action ?? "");

  if (action === "status") {
    const { count, error } = await db.from("staff_accounts")
      .select("id", { count: "exact", head: true }).eq("role", "owner").eq("active", true);
    if (error) return json({ error: "database_error" }, 500);
    const { data: storage, error: storageError } = await db.from("telegram_storage_config")
      .select("bot_verified_at").eq("singleton", true).maybeSingle();
    if (storageError) return json({ error: "database_error" }, 500);
    const initialized = (count ?? 0) > 0;
    return json({ owner_initialized: initialized, owner_setup_available: !initialized,
      storage_channel_connected: Boolean(storage), storage_channel_verified: Boolean(storage?.bot_verified_at) });
  }

  if (action === "bootstrap") {
    const expected = Deno.env.get("OWNER_BOOTSTRAP_SECRET") ?? "";
    if (!expected || !safeEqual(String(body.bootstrap_secret ?? ""), expected)) return json({ error: "unauthorized" }, 401);
    if (!validUsername(body.username) || !validPassword(body.password)) return json({ error: "invalid_credentials" }, 400);
    const username = body.username.trim();
    const normalized = username.toLowerCase();
    const { data: existingOwner, error: ownerLookupError } = await db.from("staff_accounts")
      .select("id,username,username_normalized,role,active").eq("role", "owner").maybeSingle();
    if (ownerLookupError) return json({ error: "database_error" }, 500);

    let ownerUserId: string;
    if (existingOwner) {
      if (existingOwner.username_normalized !== normalized || existingOwner.active) {
        return json({ error: "owner_already_initialized" }, 409);
      }
      const { data: updatedAuth, error: passwordError } = await db.auth.admin.updateUserById(
        existingOwner.id, { password: String(body.password), email_confirm: true },
      );
      if (passwordError || !updatedAuth.user) return json({ error: "owner_password_reset_failed" }, 400);
      const { error: activateError } = await db.from("staff_accounts").update({
        username, username_normalized: normalized, active: true, updated_at: new Date().toISOString(),
      }).eq("id", existingOwner.id).eq("role", "owner").eq("active", false);
      if (activateError) return json({ error: "owner_activation_failed" }, 500);
      ownerUserId = existingOwner.id;
    } else {
      const { data: created, error: createError } = await db.auth.admin.createUser({
        email: emailFor(username), password: body.password, email_confirm: true,
      });
      if (createError || !created.user) return json({ error: "owner_creation_failed" }, 400);
      const { error } = await db.from("staff_accounts").insert({
        id: created.user.id, username, username_normalized: normalized,
        role: "owner", active: true,
      });
      if (error) {
        await db.auth.admin.deleteUser(created.user.id);
        return json({ error: "owner_creation_failed" }, 500);
      }
      ownerUserId = created.user.id;
    }
    const { data: sessionData, error: sessionError } = await db.auth.signInWithPassword({
      email: emailFor(username), password: String(body.password),
    });
    if (sessionError || !sessionData.session) return json({ error: "owner_session_creation_failed" }, 500);
    return json({ ok: true, access_token: sessionData.session.access_token,
      refresh_token: sessionData.session.refresh_token, expires_in: sessionData.session.expires_in,
      user: { id: ownerUserId, username, role: "owner" } });
  }

  if (action === "request") {
    const expected = Deno.env.get("STAFF_SHARED_PASSWORD") ?? "";
    if (!expected || !safeEqual(String(body.shared_password ?? ""), expected)) return json({ error: "invalid_shared_password" }, 401);
    if (!validUsername(body.username) || !validPassword(body.password)) return json({ error: "invalid_request" }, 400);
    const username = body.username.trim();
    const normalized = username.toLowerCase();
    const { data: existing } = await db.from("staff_access_requests").select("id").eq("username_normalized", normalized).maybeSingle();
    const { data: existingStaff } = await db.from("staff_accounts").select("id").eq("username_normalized", normalized).maybeSingle();
    if (existing || existingStaff) return json({ error: "username_unavailable" }, 409);
    const { data: created, error: createError } = await db.auth.admin.createUser({
      email: emailFor(username), password: body.password, email_confirm: true,
    });
    if (createError || !created.user) return json({ error: "username_unavailable" }, 409);
    const { error: accountError } = await db.from("staff_accounts").insert({
      id: created.user.id, username, username_normalized: normalized, role: "viewer", active: false,
    });
    const { error: requestError } = accountError ? { error: accountError } : await db.from("staff_access_requests").insert({
      auth_user_id: created.user.id, username, username_normalized: normalized, status: "pending",
    });
    if (accountError || requestError) {
      await db.auth.admin.deleteUser(created.user.id);
      return json({ error: "request_creation_failed" }, 500);
    }
    return json({ ok: true, status: "pending" });
  }

  const authHeader = req.headers.get("authorization") ?? "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7) : "";
  if (!token) return json({ error: "unauthorized" }, 401);
  const { data: authData, error: authError } = await db.auth.getUser(token);
  if (authError || !authData.user) return json({ error: "unauthorized" }, 401);
  const actorId = authData.user.id;
  const { data: actor, error: actorError } = await db.from("staff_accounts")
    .select("id,username,role,active").eq("id", actorId).maybeSingle();
  if (actorError || !actor) return json({ error: "staff_inactive" }, 403);
  if (action === "me" && !actor.active) {
    const { data: requestRow } = await db.from("staff_access_requests")
      .select("status").eq("auth_user_id", actorId).maybeSingle();
    return json({ status: requestRow?.status ?? "inactive" }, 403);
  }
  if (!actor.active) return json({ error: "staff_inactive" }, 403);

  if (action === "me") return json({ user: { id: actor.id, username: actor.username, role: actor.role, active: actor.active } });

  if (action === "pending_requests") {
    if (!["owner", "administrator"].includes(actor.role)) return json({ error: "forbidden" }, 403);
    const { data, error } = await db.from("staff_access_requests")
      .select("id,auth_user_id,username,status,requested_at").eq("status", "pending")
      .order("requested_at", { ascending: true }).limit(20);
    if (error) return json({ error: "database_error" }, 500);
    return json({ items: data ?? [] });
  }

  if (action === "staff") {
    if (!["owner", "administrator"].includes(actor.role)) return json({ error: "forbidden" }, 403);
    let query = db.from("staff_accounts")
      .select("id,username,role,active,created_at")
      .order("created_at", { ascending: true }).limit(100);
    if (actor.role === "administrator") {
      query = query.neq("role", "owner").neq("role", "administrator");
    }
    const { data, error } = await query;
    if (error) return json({ error: "database_error" }, 500);
    return json({ items: data ?? [] });
  }

  if (action === "decide_request") {
    if (!["owner", "administrator"].includes(actor.role)) return json({ error: "forbidden" }, 403);
    const id = String(body.id ?? "");
    const approve = body.approve === true;
    const role = String(body.role ?? "viewer");
    if (approve && !["administrator", "editor", "moderator", "viewer"].includes(role)) return json({ error: "invalid_role" }, 400);
    if (approve && role === "administrator" && actor.role !== "owner") return json({ error: "forbidden" }, 403);
    const { error: decisionError } = await db.rpc("decide_staff_access_request", {
      p_request_id: id,
      p_approver_id: actorId,
      p_approve: approve,
      p_role: role,
    });
    if (decisionError) {
      if (decisionError.code === "23505") return json({ error: "administrator_exists" }, 409);
      if (decisionError.code === "P0002") return json({ error: "request_not_pending" }, 404);
      if (decisionError.code === "22023") return json({ error: "invalid_role" }, 400);
      return json({ error: "database_error" }, 500);
    }
    return json({ ok: true });
  }

  if (action === "update_staff") {
    if (!["owner", "administrator"].includes(actor.role)) return json({ error: "forbidden" }, 403);
    const id = String(body.id ?? "");
    const active = body.active;
    if (typeof active !== "boolean") return json({ error: "invalid_request" }, 400);
    const { data: target } = await db.from("staff_accounts").select("role").eq("id", id).maybeSingle();
    if (!target || target.role === "owner" ||
        (actor.role === "administrator" && target.role === "administrator")) {
      return json({ error: "forbidden" }, 403);
    }
    const { error } = await db.from("staff_accounts").update({ active, updated_at: new Date().toISOString() }).eq("id", id);
    if (error) return json({ error: "database_error" }, 500);
    return json({ ok: true });
  }
  return json({ error: "unknown_action" }, 400);
});
