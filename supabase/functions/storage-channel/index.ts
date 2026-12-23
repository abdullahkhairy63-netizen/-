import { createClient } from "npm:@supabase/supabase-js@2";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
});

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !serviceKey) return json({ error: "service_not_configured" }, 503);

  const authorization = req.headers.get("authorization") ?? "";
  const token = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (!token) return json({ error: "unauthorized" }, 401);

  let body: Record<string, unknown>;
  try {
    const raw = await req.text();
    if (new TextEncoder().encode(raw).length > 8 * 1024) return json({ error: "payload_too_large" }, 413);
    body = JSON.parse(raw);
  } catch {
    return json({ error: "invalid_json" }, 400);
  }

  const chatId = String(body.chat_id ?? "").trim();
  const title = String(body.channel_title ?? "").trim();
  if (!/^-?[0-9]{5,20}$/.test(chatId) || !title || title.length > 180) {
    return json({ error: "invalid_channel" }, 400);
  }

  const db = createClient(url, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: auth, error: authError } = await db.auth.getUser(token);
  if (authError || !auth.user) return json({ error: "unauthorized" }, 401);

  const { data: owner, error: ownerError } = await db.from("staff_accounts")
    .select("id,role,active").eq("id", auth.user.id).maybeSingle();
  if (ownerError || owner?.role !== "owner" || owner.active !== true) {
    return json({ error: "owner_only" }, 403);
  }

  const { error } = await db.from("telegram_storage_config").upsert({
    singleton: true,
    chat_id: chatId,
    channel_title: title,
    connected_by: auth.user.id,
    connected_at: new Date().toISOString(),
    updated_at: new Date().toISOString(),
  }, { onConflict: "singleton" });
  if (error) return json({ error: "storage_channel_save_failed" }, 500);

  return json({ ok: true, channel_title: title });
});
