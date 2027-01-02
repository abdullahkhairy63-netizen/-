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

async function deleteRequestPrompt(db: any, requestId: string): Promise<boolean> {
  const botToken = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
  if (!botToken) return false;
  const { data, error } = await db.rpc("get_content_request_prompt", { p_request_id: requestId }) as { data: any; error: unknown };
  const prompt = Array.isArray(data) ? data[0] : data;
  if (error || !prompt?.telegram_chat_id || !prompt?.telegram_request_message_id) return false;
  try {
    await telegram(botToken, "deleteMessage", {
      chat_id: prompt.telegram_chat_id,
      message_id: prompt.telegram_request_message_id,
    });
    return true;
  } catch { return false; }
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

  if (action === "create_character") {
    if (!canPublish) return json({ error: "forbidden" }, 403);
    const name = String(body.name ?? "").trim();
    const biography = String(body.biography ?? "").trim();
    const imageUrl = String(body.image_url ?? "").trim();
    if (name.length < 2 || name.length > 80 || biography.length > 4000 ||
        (imageUrl && (!imageUrl.startsWith("https://") || imageUrl.length > 2048))) {
      return json({ error: "invalid_character_data" }, 400);
    }
    const slug = "conan-character-" + crypto.randomUUID().replaceAll("-", "");
    const { data, error } = await db.from("character_profiles").insert({
      id: crypto.randomUUID(), slug, name, biography: biography || null,
      image_url: imageUrl || null, status: "published", published_at: new Date().toISOString(),
    }).select("id,name").single();
    if (error || !data) return json({ error: "character_create_failed" }, 500);
    return json({ ok: true, character: data });
  }

  if (action === "create_design") {
    if (!canPublish) return json({ error: "forbidden" }, 403);
    const title = String(body.title ?? "").trim();
    const description = String(body.description ?? "").trim();
    const imageUrl = String(body.image_url ?? "").trim();
    if (title.length < 2 || title.length > 120 || description.length > 4000 ||
        !imageUrl.startsWith("https://") || imageUrl.length > 2048) {
      return json({ error: "invalid_design_data" }, 400);
    }
    const id = crypto.randomUUID();
    const slug = "conan-design-" + crypto.randomUUID().replaceAll("-", "");
    const now = new Date().toISOString();
    const { data, error } = await db.from("catalog_items").insert({
      id, content_type: "design", slug, title, synopsis: description || null,
      poster_url: imageUrl, status: "published", published_at: now,
      created_by: actor.id, created_at: now, updated_at: now,
    }).select("id,title").single();
    if (error || !data) return json({ error: "design_create_failed" }, 500);
    return json({ ok: true, design: data });
  }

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

    // Keep the upload webhook healthy even if Telegram configuration was changed
    // after the owner originally verified the storage channel.
    const webhookSecret = Deno.env.get("TELEGRAM_WEBHOOK_SECRET") ?? "";
    if (!webhookSecret || !/^[A-Za-z0-9_-]{1,256}$/.test(webhookSecret)) {
      return json({ error: "telegram_webhook_secret_not_configured" }, 503);
    }
    const webhookBaseUrl = url.endsWith("/") ? url.slice(0, -1) : url;
    const webhookUrl = webhookBaseUrl + "/functions/v1/telegram-webhook";
    try {
      const webhookInfo = await telegram(botToken, "getWebhookInfo", {}) as Record<string, any>;
      const allowed = Array.isArray(webhookInfo.allowed_updates) ? webhookInfo.allowed_updates : [];
      if (webhookInfo.url !== webhookUrl || webhookInfo.last_error_message ||
          !allowed.includes("channel_post") || !allowed.includes("callback_query")) {
        await telegram(botToken, "setWebhook", {
          url: webhookUrl,
          secret_token: webhookSecret,
          allowed_updates: ["channel_post", "callback_query"],
          drop_pending_updates: false,
        });
      }
    } catch {
      return json({ error: "telegram_webhook_not_ready" }, 502);
    }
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
    ].join("\n");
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

  if (action === "list_catalog") {
    if (!canPublish) return json({ error: "forbidden" }, 403);
    const entries: Record<string, any>[] = [];
    for (let offset = 0; offset < 5000; offset += 1000) {
      const { data: page, error } = await db.from("catalog_entries")
        .select("id,entry_type,entry_number,title,catalog_items!inner(content_type,title)")
        .eq("status", "published").order("entry_number", { ascending: true })
        .range(offset, offset + 999);
      if (error) return json({ error: "catalog_read_failed" }, 500);
      entries.push(...(page ?? []));
      if (!page || page.length < 1000) break;
    }
    const standalone: Record<string, any>[] = [];
    for (let offset = 0; offset < 3000; offset += 1000) {
      const { data: page, error } = await db.from("catalog_items")
        .select("id,content_type,title").eq("status", "published")
        .in("content_type", ["movie", "special", "ova", "ona", "news", "post", "event", "design"])
        .order("created_at", { ascending: false }).range(offset, offset + 999);
      if (error) return json({ error: "catalog_read_failed" }, 500);
      standalone.push(...(page ?? []));
      if (!page || page.length < 1000) break;
    }
    const entryItems = (entries ?? []).map((entry: Record<string, any>) => {
      const parent = Array.isArray(entry.catalog_items) ? entry.catalog_items[0] : entry.catalog_items;
      const parentTitle = String(parent?.title ?? "المحقق كونان");
      const entryTitle = String(entry.title ?? "").trim();
      const number = entry.entry_number == null ? "" : String(entry.entry_number);
      return {
        id: "entry:" + String(entry.id), target_type: "entry", target_id: String(entry.id),
        title: entryTitle || (String(entry.entry_type) === "chapter" ? "الفصل " : "الحلقة ") + number,
        subtitle: parentTitle + " • " + String(entry.entry_type ?? "content"),
      };
    });
    const standaloneItems = (standalone ?? []).map((item: Record<string, any>) => ({
      id: "item:" + String(item.id), target_type: "item", target_id: String(item.id),
      title: String(item.title ?? "محتوى"), subtitle: String(item.content_type ?? "content"),
    }));
    const { data: characters, error: charactersError } = await db.from("character_profiles")
      .select("id,name").eq("status", "published").order("name", { ascending: true }).limit(1000);
    if (charactersError) return json({ error: "catalog_read_failed" }, 500);
    const characterItems = (characters ?? []).map((character: Record<string, any>) => ({
      id: "character:" + String(character.id), target_type: "character", target_id: String(character.id),
      title: String(character.name ?? "شخصية"), subtitle: "شخصية",
    }));
    return json({ items: [...entryItems, ...standaloneItems, ...characterItems] });
  }

  if (action === "archive_catalog") {
    if (!canPublish) return json({ error: "forbidden" }, 403);
    const targetType = String(body.target_type ?? "");
    const targetId = String(body.target_id ?? "");
    if (!targetId || !["entry", "item", "character"].includes(targetType)) return json({ error: "invalid_catalog_target" }, 400);
    if (targetType === "character") {
      const { data: character, error: characterError } = await db.from("character_profiles")
        .select("id,status").eq("id", targetId).maybeSingle();
      if (characterError || !character) return json({ error: "catalog_item_not_found" }, 404);
      if (character.status !== "published") return json({ error: "catalog_item_not_published" }, 409);
      const { error: archiveError } = await db.from("character_profiles")
        .update({ status: "archived", updated_at: new Date().toISOString() }).eq("id", targetId);
      if (archiveError) return json({ error: "catalog_archive_failed" }, 500);
    } else if (targetType === "entry") {
      const { data: entry, error: entryError } = await db.from("catalog_entries")
        .select("id,status").eq("id", targetId).maybeSingle();
      if (entryError || !entry) return json({ error: "catalog_item_not_found" }, 404);
      if (entry.status !== "published") return json({ error: "catalog_item_not_published" }, 409);
      const { error: archiveError } = await db.from("catalog_entries")
        .update({ status: "archived", updated_at: new Date().toISOString() }).eq("id", targetId);
      if (archiveError) return json({ error: "catalog_archive_failed" }, 500);
      const { error: mediaError } = await db.from("catalog_media")
        .update({ status: "retired" }).eq("catalog_entry_id", targetId).eq("status", "approved");
      if (mediaError) return json({ error: "catalog_media_retire_failed" }, 500);
    } else {
      const { data: item, error: itemError } = await db.from("catalog_items")
        .select("id,status").eq("id", targetId).maybeSingle();
      if (itemError || !item) return json({ error: "catalog_item_not_found" }, 404);
      if (item.status !== "published") return json({ error: "catalog_item_not_published" }, 409);
      const { error: archiveError } = await db.from("catalog_items")
        .update({ status: "archived", updated_at: new Date().toISOString() }).eq("id", targetId);
      if (archiveError) return json({ error: "catalog_archive_failed" }, 500);
      const { error: mediaError } = await db.from("catalog_media")
        .update({ status: "retired" }).eq("catalog_item_id", targetId).eq("status", "approved");
      if (mediaError) return json({ error: "catalog_media_retire_failed" }, 500);
    }
    return json({ ok: true, archived: true });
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
    const deleted = await deleteRequestPrompt(db, requestId);
    return json({ ...(data ?? { ok: true }), request_message_deleted: deleted });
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
    const deleted = await deleteRequestPrompt(db, requestId);
    return json({ ...(data ?? { ok: true }), request_message_deleted: deleted });
  }
  return json({ error: "unknown_action" }, 400);
});
