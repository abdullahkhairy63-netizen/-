import { createClient } from "npm:@supabase/supabase-js@2";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
});
async function telegram(token: string, method: string, payload: Record<string, unknown>) {
  const response = await fetch(`https://api.telegram.org/bot${token}/${method}`, {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(payload),
  });
  const result = await response.json().catch(() => null);
  if (!response.ok || result?.ok !== true) throw new Error("telegram_api_error");
  return result.result;
}
Deno.serve(async (req: Request) => {
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !serviceKey) return json({ error: "service_not_configured" }, 503);
  const db = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });

  if (req.method === "GET") {
    const { data, error } = await db.from("telegram_storage_config")
      .select("chat_id,channel_title,invite_link,bot_verified_at").eq("singleton", true).maybeSingle();
    if (error) return json({ error: "storage_config_read_failed" }, 503);
    if (!data?.invite_link || !data.bot_verified_at) return json({ error: "storage_not_ready" }, 404);
    return json({ chat_id: data.chat_id, channel_title: data.channel_title, invite_link: data.invite_link });
  }
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const authorization = req.headers.get("authorization") ?? "";
  const token = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (!token) return json({ error: "unauthorized" }, 401);

  let body: Record<string, unknown>;
  try {
    const raw = await req.text();
    if (new TextEncoder().encode(raw).length > 8 * 1024) return json({ error: "payload_too_large" }, 413);
    body = JSON.parse(raw);
  } catch { return json({ error: "invalid_json" }, 400); }

  const { data: auth, error: authError } = await db.auth.getUser(token);
  if (authError || !auth.user) return json({ error: "unauthorized" }, 401);
  const { data: owner, error: ownerError } = await db.from("staff_accounts")
    .select("id,role,active").eq("id", auth.user.id).maybeSingle();
  if (ownerError || owner?.role !== "owner" || owner.active !== true) return json({ error: "owner_only" }, 403);

  const action = String(body.action ?? "register");
  if (action === "register") {
    const chatId = String(body.chat_id ?? "").trim();
    const title = String(body.channel_title ?? "").trim();
    const inviteLink = String(body.invite_link ?? "").trim();
    if (!/^-?[0-9]{5,20}$/.test(chatId) || !title || title.length > 180 ||
        !/^https:\/\/(t\.me|telegram\.me)\/(\+|joinchat\/)[A-Za-z0-9_-]+$/.test(inviteLink)) {
      return json({ error: "invalid_channel" }, 400);
    }
    const { error } = await db.from("telegram_storage_config").upsert({
      singleton: true, chat_id: chatId, channel_title: title, invite_link: inviteLink,
      connected_by: auth.user.id, connected_at: new Date().toISOString(),
      updated_at: new Date().toISOString(), bot_verified_at: null,
    }, { onConflict: "singleton" });
    if (error) return json({ error: "storage_channel_save_failed" }, 500);
    return json({ ok: true, channel_title: title, bot_verified: false });
  }

  if (action === "verify_bot") {
    const botToken = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
    if (!botToken) return json({ error: "telegram_bot_not_configured" }, 503);
    const { data: storage, error } = await db.from("telegram_storage_config")
      .select("chat_id").eq("singleton", true).maybeSingle();
    if (error || !storage?.chat_id) return json({ error: "storage_channel_not_registered" }, 404);
    try {
      const bot = await telegram(botToken, "getMe", {}) as Record<string, any>;
      const member = await telegram(botToken, "getChatMember", { chat_id: storage.chat_id, user_id: bot.id }) as Record<string, any>;
      if (!["administrator", "creator"].includes(String(member.status)) || member.can_post_messages !== true) {
        return json({ error: "bot_admin_post_permission_required" }, 409);
      }
      const webhookSecret = Deno.env.get("TELEGRAM_WEBHOOK_SECRET") ?? "";
      if (!webhookSecret || !/^[A-Za-z0-9_-]{1,256}$/.test(webhookSecret)) {
        return json({ error: "telegram_webhook_secret_not_configured" }, 503);
      }
      const webhookBaseUrl = url.endsWith("/") ? url.slice(0, -1) : url;
      const webhookUrl = webhookBaseUrl + "/functions/v1/telegram-webhook";
      await telegram(botToken, "setWebhook", {
        url: webhookUrl,
        secret_token: webhookSecret,
        allowed_updates: ["channel_post", "callback_query"],
        drop_pending_updates: false,
      });
      const { error: updateError } = await db.from("telegram_storage_config")
        .update({ bot_verified_at: new Date().toISOString(), updated_at: new Date().toISOString() })
        .eq("singleton", true);
      if (updateError) return json({ error: "storage_channel_update_failed" }, 500);
      return json({ ok: true, bot_username: bot.username ?? null, webhook_configured: true });
    } catch { return json({ error: "telegram_bot_verification_failed" }, 502); }
  }
  return json({ error: "unknown_action" }, 400);
});
