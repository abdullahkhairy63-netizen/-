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
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !serviceKey) return json({ error: "service_not_configured" }, 503);
  const authHeader = req.headers.get("authorization") ?? "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7) : "";
  if (!token) return json({ error: "unauthorized" }, 401);
  let body: Record<string, any>;
  try {
    const raw = await req.text();
    if (new TextEncoder().encode(raw).length > 16 * 1024) return json({ error: "payload_too_large" }, 413);
    body = JSON.parse(raw);
  } catch { return json({ error: "invalid_json" }, 400); }

  const db = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });
  const { data: auth, error: authError } = await db.auth.getUser(token);
  if (authError || !auth.user) return json({ error: "unauthorized" }, 401);
  const { data: actor, error: actorError } = await db.from("staff_accounts")
    .select("id,role,active").eq("id", auth.user.id).maybeSingle();
  if (actorError || !actor || actor.active !== true) return json({ error: "staff_inactive" }, 403);

  const action = String(body.action ?? "");
  const canSubmit = ["owner", "administrator", "editor"].includes(actor.role);
  const canReview = ["owner", "administrator", "editor"].includes(actor.role);
  const canPublish = ["owner", "administrator"].includes(actor.role);

  if (action === "create_request") {
    if (!canSubmit) return json({ error: "forbidden" }, 403);
    const kind = String(body.kind ?? "");
    if (!["episode", "chapter", "news", "movie", "special", "ova", "event"].includes(kind)) {
      return json({ error: "invalid_content_kind" }, 400);
    }
    const { data: storage, error: storageError } = await db.from("telegram_storage_config")
      .select("chat_id,bot_verified_at").eq("singleton", true).maybeSingle();
    if (storageError || !storage?.chat_id || !storage.bot_verified_at) return json({ error: "storage_channel_not_ready" }, 409);
    const botToken = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
    if (!botToken) return json({ error: "telegram_bot_not_configured" }, 503);
    let number: number | null = body.entry_number == null ? null : Number(body.entry_number);
    if (kind === "episode" && number == null) {
      const { data: nextNumber, error: nextError } = await db.rpc("next_conan_episode_number");
      if (nextError) return json({ error: "next_episode_number_failed" }, 500);
      number = Number(nextNumber);
    }
    if ((kind === "episode" || kind === "chapter") && (!Number.isSafeInteger(number) || Number(number) < 1)) {
      return json({ error: "invalid_entry_number" }, 400);
    }
    const slot = kind === "episode" ? "الحلقة " + number : kind === "chapter" ? "الفصل " + number :
      String(body.title ?? (kind === "news" ? "خبر جديد" : kind === "movie" ? "فيلم جديد" : kind === "event" ? "حدث جديد" : "محتوى جديد"));
    const requestId = crypto.randomUUID();
    const { data, error } = await db.rpc("create_content_request", {
      p_request_id: requestId,
      p_kind: kind,
      p_entry_number: kind === "episode" || kind === "chapter" ? number : null,
      p_title: slot,
      p_chat_id: storage.chat_id,
      p_request_message_id: null,
      p_actor_id: actor.id,
    });
    if (error) {
      if ((error.message ?? "").includes("active_request_exists")) return json({ error: "active_request_exists" }, 409);
      return json({ error: "content_request_save_failed" }, 500);
    }

    const prompt = [
      "طلب إضافة محتوى — المتحري الصغير",
      "النوع: " + kind,
      "الخانة: " + slot,
      "رمز الطلب: " + requestId,
      "ارفع الملفات مباشرة في القناة بدون الرد على رسالة الطلب. ارفع الجودات المتاحة فقط.",
      "بعد الانتهاء اضغط زر تم الرفع، أو اكتب /done " + requestId + "، وسيعرض البوت الملفات والجودات التي وصلت فعلًا.",
    ].join("\\n");
    let sent: Record<string, any>;
    try {
      sent = await telegram(botToken, "sendMessage", {
        chat_id: storage.chat_id,
        text: prompt,
        reply_markup: { inline_keyboard: [[{ text: "تم الرفع", callback_data: "tc_upload_done:" + requestId }]] },
      }) as Record<string, any>;
    } catch {
      await db.rpc("cancel_content_request", { p_request_id: requestId, p_actor_id: actor.id });
      return json({ error: "telegram_request_send_failed" }, 502);
    }
    const { error: promptError } = await db.rpc("set_content_request_prompt", {
      p_request_id: requestId, p_chat_id: storage.chat_id, p_message_id: sent.message_id,
    });
    if (promptError) {
      await telegram(botToken, "deleteMessage", { chat_id: storage.chat_id, message_id: sent.message_id }).catch(() => null);
      await db.rpc("cancel_content_request", { p_request_id: requestId, p_actor_id: actor.id });
      return json({ error: "content_request_prompt_save_failed" }, 500);
    }
    return json({ ok: true, ...data });
  }

  if (action === "list_requests") {
    if (!canReview) return json({ error: "forbidden" }, 403);
    const { data, error } = await db.rpc("list_content_requests", { p_limit: 50 });
    if (error) return json({ error: "requests_read_failed" }, 500);
    return json({ items: Array.isArray(data) ? data : [] });
  }

  const requestId = String(body.request_id ?? "");
  if (!requestId) return json({ error: "request_id_required" }, 400);
  if (action === "decide_request") {
    if (!canReview) return json({ error: "forbidden" }, 403);
    const { data, error } = await db.rpc("decide_content_request", {
      p_request_id: requestId, p_approve: body.approve === true, p_actor_id: actor.id,
    });
    if (error) {
      const code = error.message ?? "";
      if (code.includes("no_submissions")) return json({ error: "no_submissions" }, 409);
      if (code.includes("invalid_request_state")) return json({ error: "invalid_request_state" }, 409);
      return json({ error: "request_decision_failed" }, 500);
    }
    return json(data ?? { ok: true });
  }
  if (action === "cancel_request") {
    if (!canReview) return json({ error: "forbidden" }, 403);
    const { data, error } = await db.rpc("cancel_content_request", {
      p_request_id: requestId, p_actor_id: actor.id,
    });
    if (error) {
      if ((error.message ?? "").includes("invalid_request_state")) return json({ error: "invalid_request_state" }, 409);
      return json({ error: "request_cancel_failed" }, 500);
    }
    return json(data ?? { ok: true });
  }
  if (action === "verify_request") {
    if (!canPublish) return json({ error: "forbidden" }, 403);
    const { data, error } = await db.rpc("verify_content_request", { p_request_id: requestId, p_actor_id: actor.id });
    if (error) {
      const code = error.message ?? "";
      if (code.includes("no_usable_media")) return json({ error: "no_usable_media" }, 409);
      if (code.includes("no_approved_submissions")) return json({ error: "no_approved_submissions" }, 409);
      if (code.includes("news_text_required")) return json({ error: "news_text_required" }, 409);
      return json({ error: "request_verification_failed" }, 409);
    }
    return json(data ?? { ok: true });
  }
  if (action === "publish_request") {
    if (!canPublish) return json({ error: "forbidden" }, 403);
    const { data, error } = await db.rpc("publish_content_request", { p_request_id: requestId, p_actor_id: actor.id });
    if (error) {
      const code = error.message ?? "";
      if (code.includes("no_publishable_media")) return json({ error: "no_publishable_media" }, 409);
      if (code.includes("invalid_request_state")) return json({ error: "invalid_request_state" }, 409);
      return json({ error: "content_publish_failed" }, 500);
    }
    return json(data ?? { ok: true });
  }
  return json({ error: "unknown_action" }, 400);
});
