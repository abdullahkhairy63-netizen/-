const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store"
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS });
}


function corsJson(request, env, data, status = 200) {
  const origin = request.headers.get("origin");
  const allowed = (env.ALLOWED_ORIGINS || "").split(",").map(value => value.trim()).filter(Boolean);
  const headers = { ...JSON_HEADERS, vary: "Origin", "access-control-allow-methods": "GET,POST,OPTIONS", "access-control-allow-headers": "Authorization,Content-Type" };
  if (origin && allowed.includes(origin)) headers["access-control-allow-origin"] = origin;
  return new Response(JSON.stringify(data), { status, headers });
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

async function telegramApi(env, method, payload = {}) {
  const response = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload)
  });
  const result = await response.json().catch(() => null);
  if (!response.ok || result?.ok !== true) {
    throw new Error("TELEGRAM_API_ERROR");
  }
  return result.result;
}

async function getStorageChatId(env) {
  let configured = null;
  try {
    configured = await env.DB.prepare(
      "SELECT storage_chat_id FROM platform_owner WHERE singleton = 1 LIMIT 1"
    ).first();
  } catch { /* The platform has no owner channel before bootstrap. */ }
  return String(configured?.storage_chat_id || env.TELEGRAM_STORAGE_CHAT_ID || "");
}

function roleIsOwner(user) {
  return user?.role === "owner";
}

function extractMedia(message) {
  if (message.video) {
    return {
      file: message.video,
      fileName: message.video.file_name || "",
      mimeType: message.video.mime_type || "video/mp4",
      kind: "video",
      durationMs: Number.isFinite(message.video.duration) ? message.video.duration * 1000 : null
    };
  }
  if (message.document) {
    return { file: message.document, fileName: message.document.file_name || "", mimeType: message.document.mime_type || null, kind: "document", durationMs: null };
  }
  if (message.audio) {
    return { file: message.audio, fileName: message.audio.file_name || "", mimeType: message.audio.mime_type || "audio/mpeg", kind: "audio", durationMs: Number.isFinite(message.audio.duration) ? message.audio.duration * 1000 : null };
  }
  if (message.animation) {
    return { file: message.animation, fileName: message.animation.file_name || "", mimeType: message.animation.mime_type || "video/mp4", kind: "animation", durationMs: Number.isFinite(message.animation.duration) ? message.animation.duration * 1000 : null };
  }
  if (Array.isArray(message.photo) && message.photo.length) {
    return { file: message.photo[message.photo.length - 1], fileName: "", mimeType: "image/jpeg", kind: "photo", durationMs: null };
  }
  return null;
}

function qualityFrom(text) {
  const value = String(text || "").toLowerCase().replace(/\b(2160|1440|1080|720|480|360)\b(?!p)/g, "$1p");
  if (/\b(2160p|4k|uhd)\b/.test(value)) return "2160p";
  if (/\b(1440p|2k)\b/.test(value)) return "1440p";
  if (/\b(1080p|fhd|full[ ._-]?hd)\b/.test(value)) return "1080p";
  if (/\b(720p|hd)\b/.test(value)) return "720p";
  if (/\b(480p)\b/.test(value)) return "480p";
  if (/\b(360p)\b/.test(value)) return "360p";
  return "غير محدد";
}

function containerFrom(fileName) {
  const match = String(fileName || "").toLowerCase().match(/\.([a-z0-9]{2,8})$/);
  return match ? match[1] : null;
}


async function approvedTelegramUsers(env) {
  const configured = String(env.TELEGRAM_APPROVER_IDS || "").split(",").map(value => value.trim()).filter(Boolean);
  let owner = null;
  try {
    owner = await env.DB.prepare(
      "SELECT telegram_user_id FROM platform_owner WHERE singleton = 1 LIMIT 1"
    ).first();
  } catch { /* Legacy test fixtures may not include platform_owner. */ }
  if (owner?.telegram_user_id) configured.push(String(owner.telegram_user_id));
  return new Set(configured);
}

async function processNewsApprovalCallback(update, env) {
  const query = update.callback_query;
  const match = String(query?.data || "").match(/^tc_news_done:([a-f0-9-]{36})$/i);
  const senderId = String(query?.from?.id || "");
  const message = query?.message;
  const chatId = String(message?.chat?.id || "");
  const messageId = String(message?.message_id || "");
  const newsChatId = String(env.TELEGRAM_NEWS_CHAT_ID || "");
  const allowed = await approvedTelegramUsers(env);
  let approved = false;
  let answer = "الطلب غير صالح أو انتهت صلاحيته.";
  if (!allowed.has(senderId)) answer = "غير مصرح لك باعتماد الطلب.";
  else if (match && newsChatId && chatId === newsChatId) {
    const row = await env.DB.prepare(
      "SELECT n.id, n.status, n.upload_request_id FROM news_submissions n JOIN upload_requests r ON r.id = n.upload_request_id " +
      "WHERE r.telegram_chat_id = ? AND r.telegram_request_message_id = ? AND n.upload_request_id = ? LIMIT 1"
    ).bind(chatId, messageId, match[1]).first();
    if (row && ["pending", "approved"].includes(row.status)) {
      const now = new Date().toISOString();
      await env.DB.prepare("UPDATE news_submissions SET status = 'approved', updated_at = ? WHERE id = ? AND status = 'pending'")
        .bind(now, row.id).run();
      await env.DB.prepare(
        "INSERT OR IGNORE INTO telegram_upload_approvals (upload_request_id, telegram_user_id, telegram_username, telegram_message_id, approved_at, telegram_update_id) VALUES (?, ?, ?, ?, ?, ?)"
      ).bind(row.upload_request_id, senderId, query.from.username || null, messageId, now, update.update_id).run();
      await env.DB.prepare("UPDATE upload_requests SET status = 'confirmed', confirmed_at = ?, updated_at = ? WHERE id = ? AND status IN ('pending','collecting')")
        .bind(now, now, row.upload_request_id).run();
      approved = true;
      answer = "تم استلام الخبر واعتماده للمراجعة. لم يُنشر بعد.";
      await telegramApi(env, "editMessageReplyMarkup", { chat_id: chatId, message_id: Number(messageId), reply_markup: { inline_keyboard: [] } }).catch(() => null);
    } else if (row?.status === "verified" || row?.status === "published") {
      approved = true;
      answer = "الخبر معتمد بالفعل.";
    }
  }
  await telegramApi(env, "answerCallbackQuery", { callback_query_id: query.id, text: answer, show_alert: !approved }).catch(() => null);
  await env.DB.prepare("UPDATE telegram_updates SET processing_status = ?, processed_at = ? WHERE update_id = ?")
    .bind(approved ? "processed" : "ignored", new Date().toISOString(), update.update_id).run();
  return json({ ok: true, approved });
}

async function processApprovalCallback(update, env) {
  const query = update.callback_query;
  const data = String(query?.data || "");
  const match = data.match(/^tc_done:([a-f0-9-]{36})$/i);
  const senderId = String(query?.from?.id || "");
  const message = query?.message;
  const chatId = String(message?.chat?.id || "");
  const messageId = String(message?.message_id || "");
  const allowedUsers = await approvedTelegramUsers(env);

  let answer = "الطلب غير صالح أو انتهت صلاحيته.";
  let approved = false;
  const storageId = await getStorageChatId(env);
  if (!allowedUsers.has(senderId)) {
    answer = "غير مصرح لك باعتماد الطلب.";
  } else if (match && chatId === storageId) {
    const requestId = match[1];
    const requestRow = await env.DB.prepare(
      "SELECT id, status, expected_qualities_json FROM upload_requests WHERE id = ? AND telegram_chat_id = ? AND telegram_request_message_id = ? LIMIT 1"
    ).bind(requestId, chatId, messageId).first();
    if (requestRow && ["pending", "collecting"].includes(requestRow.status)) {
      const assets = await env.DB.prepare(
        "SELECT quality_label FROM media_assets WHERE upload_request_id = ? AND status = 'pending'"
      ).bind(requestId).all();
      const receivedQualities = new Set((assets.results || []).map(asset => asset.quality_label));
      let expectedQualities = [];
      try { expectedQualities = JSON.parse(requestRow.expected_qualities_json || "[]"); } catch { expectedQualities = []; }
      if (!Array.isArray(expectedQualities)) expectedQualities = [];
      const missingQualities = expectedQualities.filter(quality => !receivedQualities.has(quality));
      if ((assets.results?.length || 0) > 0 && missingQualities.length === 0) {
        const now = new Date().toISOString();
        const inserted = await env.DB.prepare(
          "INSERT OR IGNORE INTO telegram_upload_approvals (upload_request_id, telegram_user_id, telegram_username, telegram_message_id, approved_at, telegram_update_id) VALUES (?, ?, ?, ?, ?, ?)"
        ).bind(requestId, senderId, query.from.username || null, messageId, now, update.update_id).run();
        if ((inserted.meta?.changes ?? 0) > 0) {
          await env.DB.prepare(
            "INSERT INTO audit_events (id, actor_staff_id, action, entity_type, entity_id, metadata_json, created_at) VALUES (?, NULL, 'telegram.upload_request.approved', 'upload_request', ?, ?, ?)"
          ).bind(crypto.randomUUID(), requestId, JSON.stringify({ telegram_user_id: senderId, telegram_username: query.from.username || null }), now).run();
        }
        const approval = await env.DB.prepare(
          "SELECT upload_request_id FROM telegram_upload_approvals WHERE upload_request_id = ? LIMIT 1"
        ).bind(requestId).first();
        approved = Boolean(approval);
        answer = approved ? "تم اعتماد الطلب. أصبح متاحًا لأداة TeleDrive للسحب." : "تعذر اعتماد الطلب.";
        if (approved) {
          await telegramApi(env, "editMessageReplyMarkup", {
            chat_id: chatId,
            message_id: Number(messageId),
            reply_markup: { inline_keyboard: [] }
          }).catch(() => null);
        }
      } else {
        answer = (assets.results?.length || 0) === 0
          ? "ارفع ملفًا واحدًا على الأقل كرد على الطلب قبل الاعتماد."
          : "لسه في جودات ناقصة: " + missingQualities.join("، ");
      }
    } else {
      const prior = await env.DB.prepare(
        "SELECT upload_request_id FROM telegram_upload_approvals WHERE upload_request_id = ? LIMIT 1"
      ).bind(requestId).first();
      if (prior) {
        approved = true;
        answer = "الطلب معتمد بالفعل.";
      }
    }
  }

  await telegramApi(env, "answerCallbackQuery", {
    callback_query_id: query.id,
    text: answer,
    show_alert: !approved
  }).catch(() => null);

  await env.DB.prepare(
    "UPDATE telegram_updates SET processing_status = ?, processed_at = ? WHERE update_id = ?"
  ).bind(approved ? "processed" : "ignored", new Date().toISOString(), update.update_id).run();

  return json({ ok: true, approved });
}

async function processStorageJoinRequest(update, env, storageId) {
  const joinRequest = update.chat_join_request;
  const chatId = String(joinRequest?.chat?.id || "");
  const userId = Number(joinRequest?.from?.id);
  if (chatId !== storageId || !Number.isSafeInteger(userId) || userId <= 0) {
    await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
      .bind(new Date().toISOString(), update.update_id).run();
    return json({ ok: true, ignored: true });
  }
  // The owner explicitly chose automatic approval: accept only requests for the
  // configured private storage channel, never requests for other chats.
  await telegramApi(env, "approveChatJoinRequest", { chat_id: chatId, user_id: userId });
  await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?")
    .bind(new Date().toISOString(), update.update_id).run();
  return json({ ok: true, approved: true });
}

async function webhook(request, env) {
  const storageId = await getStorageChatId(env);
  if (!env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_WEBHOOK_SECRET) {
    return json({ error: "telegram_not_configured" }, 503);
  }
  const supplied = request.headers.get("x-telegram-bot-api-secret-token") || "";
  if (!equalBytes(await sha256(supplied), await sha256(env.TELEGRAM_WEBHOOK_SECRET))) {
    return json({ error: "unauthorized" }, 401);
  }

  let update;
  try {
    const raw = await request.text();
    if (new TextEncoder().encode(raw).length > 32 * 1024) return json({ error: "payload_too_large" }, 413);
    update = JSON.parse(raw);
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!Number.isInteger(update?.update_id)) return json({ ok: true, ignored: true });
  // Private /start is independent of channel setup; no privileged data is returned.
  if (update.message) {
    const message = update.message;
    if (message.chat?.type === "private" && /^\/start(?:\s|$)/.test(String(message.text || ""))) {
      try {
        await telegramApi(env, "sendMessage", {
          chat_id: message.chat.id,
          text: "أهلًا بك في بوت المتحري الصغير. استخدم التطبيق لتسجيل الدخول وإدارة المحتوى."
        });
        return json({ ok: true, started: true });
      } catch {
        return json({ error: "telegram_reply_failed" }, 502);
      }
    }
    return json({ ok: true, ignored: true });
  }
  if (!storageId && !env.TELEGRAM_NEWS_CHAT_ID) return json({ error: "storage_not_configured" }, 503);

  const insert = await env.DB.prepare(
    "INSERT OR IGNORE INTO telegram_updates (update_id, update_type, processing_status, received_at) VALUES (?, ?, 'received', ?)"
  ).bind(update.update_id, update.chat_join_request ? "chat_join_request" : update.callback_query ? "callback_query" : update.channel_post ? "channel_post" : update.edited_channel_post ? "edited_channel_post" : "other", new Date().toISOString()).run();
  if ((insert.meta?.changes ?? 0) === 0) {
    const prior = await env.DB.prepare(
      "SELECT processing_status FROM telegram_updates WHERE update_id = ? LIMIT 1"
    ).bind(update.update_id).first();
    if (prior?.processing_status !== "failed") return json({ ok: true, duplicate: true });
    await env.DB.prepare(
      "UPDATE telegram_updates SET processing_status = 'received', processed_at = NULL, error_code = NULL WHERE update_id = ?"
    ).bind(update.update_id).run();
  }

  try {
    if (update.chat_join_request) return await processStorageJoinRequest(update, env, storageId);
    if (update.callback_query?.data?.startsWith("tc_news_done:")) return await processNewsApprovalCallback(update, env);
    if (update.callback_query) return await processApprovalCallback(update, env);
    const message = update.channel_post || update.edited_channel_post;
    const newsChatId = String(env.TELEGRAM_NEWS_CHAT_ID || "");
    if (message && newsChatId && String(message.chat?.id) === newsChatId && message.reply_to_message?.message_id) {
      const textValue = String(message.text || message.caption || "").trim();
      if (!textValue) {
        await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
          .bind(new Date().toISOString(), update.update_id).run();
        return json({ ok: true, ignored: true, reason: "empty_news_submission" });
      }
      const requestRow = await env.DB.prepare(
        "SELECT r.id, r.catalog_item_id, i.content_type FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
        "WHERE r.telegram_chat_id = ? AND r.telegram_request_message_id = ? AND r.status IN ('pending','collecting') LIMIT 1"
      ).bind(newsChatId, String(message.reply_to_message.message_id)).first();
      if (!requestRow || requestRow.content_type !== "news") {
        await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
          .bind(new Date().toISOString(), update.update_id).run();
        return json({ ok: true, ignored: true, reason: "news_request_not_found" });
      }
      const lines = textValue.split(/\\r?\\n/);
      const title = (lines[0] || "خبر جديد").trim().slice(0, 180);
      const content = textValue.slice(0, 12000);
      const now = new Date().toISOString();
      await env.DB.prepare(
        "INSERT OR IGNORE INTO news_submissions (id, upload_request_id, telegram_chat_id, telegram_message_id, submitted_by_telegram_id, submitted_by_username, title, content, status, created_at, updated_at) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?, ?)"
      ).bind(crypto.randomUUID(), requestRow.id, newsChatId, String(message.message_id),
        String(message.from?.id || ""), message.from?.username || null, title, content, now, now).run();
      await env.DB.prepare("UPDATE upload_requests SET status = 'collecting', updated_at = ? WHERE id = ? AND status = 'pending'")
        .bind(now, requestRow.id).run();
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?")
        .bind(now, update.update_id).run();
      return json({ ok: true, news_received: true, request_id: requestRow.id });
    }
    if (!message || String(message.chat?.id) !== storageId) {
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
        .bind(new Date().toISOString(), update.update_id).run();
      return json({ ok: true, ignored: true });
    }

    const media = extractMedia(message);
    const repliedToId = message.reply_to_message?.message_id;
    if (!media || !repliedToId) {
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
        .bind(new Date().toISOString(), update.update_id).run();
      return json({ ok: true, ignored: true });
    }

    const requestRow = await env.DB.prepare(
      "SELECT id, catalog_item_id, catalog_entry_id, status FROM upload_requests " +
      "WHERE telegram_chat_id = ? AND telegram_request_message_id = ? AND status IN ('pending', 'collecting') LIMIT 1"
    ).bind(String(message.chat.id), String(repliedToId)).first();

    if (!requestRow) {
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
        .bind(new Date().toISOString(), update.update_id).run();
      return json({ ok: true, ignored: true, reason: "request_not_found" });
    }

    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    const quality = qualityFrom((message.caption || "") + " " + media.fileName);
    await env.DB.prepare(
      "INSERT OR IGNORE INTO media_assets " +
      "(id, catalog_item_id, catalog_entry_id, upload_request_id, quality_label, container, duration_ms, file_size_bytes, " +
      "telegram_chat_id, telegram_message_id, telegram_file_id, telegram_file_unique_id, file_name, mime_type, source_kind, status, created_at, updated_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?, ?)"
    ).bind(
      id, requestRow.catalog_item_id, requestRow.catalog_entry_id, requestRow.id,
      quality, containerFrom(media.fileName), media.durationMs,
      Number.isFinite(media.file.file_size) ? media.file.file_size : null,
      String(message.chat.id), String(message.message_id),
      media.file.file_id || null, media.file.file_unique_id || null,
      media.fileName || null, media.mimeType || null, media.kind || "unknown", now, now
    ).run();

    await env.DB.prepare(
      "UPDATE upload_requests SET status = 'collecting', updated_at = ? WHERE id = ? AND status = 'pending'"
    ).bind(now, requestRow.id).run();
    await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?")
      .bind(now, update.update_id).run();

    return json({ ok: true, received: true, quality });
  } catch (error) {
    await env.DB.prepare(
      "UPDATE telegram_updates SET processing_status = 'failed', processed_at = ?, error_code = ? WHERE update_id = ?"
    ).bind(new Date().toISOString(), "processing_failed", update.update_id).run();
    console.error("Telegram webhook processing failed", error instanceof Error ? error.message : "unknown");
    return json({ error: "processing_failed" }, 500);
  }
}

export async function sendUploadRequestToTelegram(env, requestId) {
  if (!env.TELEGRAM_BOT_TOKEN) return { ok: false, reason: "not_configured" };
  const row = await env.DB.prepare(
    "SELECT r.id, r.expected_qualities_json, r.notes, i.title AS item_title, i.content_type, " +
    "e.title AS entry_title, e.entry_type, e.season_number, e.entry_number " +
    "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
    "LEFT JOIN catalog_entries e ON e.id = r.catalog_entry_id WHERE r.id = ? LIMIT 1"
  ).bind(requestId).first();
  if (!row) return { ok: false, reason: "request_not_found" };
  const storageId = row.content_type === "news" ? String(env.TELEGRAM_NEWS_CHAT_ID || "") : await getStorageChatId(env);
  if (!storageId) return { ok: false, reason: row.content_type === "news" ? "news_channel_not_configured" : "storage_not_configured" };

  const expected = JSON.parse(row.expected_qualities_json || "[]");
  const lines = [
    "📥 المتحري الصغير | طلب إضافة محتوى",
    `العنوان: ${row.item_title}`,
    `النوع: ${row.content_type}`,
    row.entry_title ? `العنصر: ${row.entry_title}` : null,
    row.season_number != null ? `الموسم: ${row.season_number}` : null,
    row.entry_number != null ? `الرقم: ${row.entry_number}` : null,
    `الجودات المطلوبة: ${expected.length ? expected.join("، ") : "أي جودة متاحة"}`,
    row.notes ? `ملاحظات: ${row.notes}` : null,
    `Request ID: ${row.id}`,
    "ردّ على هذه الرسالة بالملف المطلوب فقط. اكتب الجودة في التعليق أو اسم الملف، ثم اضغط تم بعد إرسال كل الجودات. الرسائل الأخرى لا تُنشر تلقائيًا."
  ].filter(Boolean);

  try {
    const sent = await telegramApi(env, "sendMessage", {
      chat_id: storageId,
      text: lines.join("\n"),
      disable_web_page_preview: true,
      reply_markup: { inline_keyboard: [[{ text: row.content_type === "news" ? "✅ استلام الخبر واعتماده للمراجعة" : "✅ تم — اعتماد الملفات والسماح بالسحب", callback_data: `${row.content_type === "news" ? "tc_news_done" : "tc_done"}:${requestId}` }]] }
    });
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE upload_requests SET telegram_chat_id = ?, telegram_request_message_id = ?, status = 'collecting', updated_at = ? WHERE id = ?"
    ).bind(String(sent.chat.id), String(sent.message_id), now, requestId).run();
    return { ok: true, message_id: sent.message_id };
  } catch {
    return { ok: false, reason: "telegram_send_failed" };
  }
}

export async function handleTelegramRoute(request, env, user = null) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method.toUpperCase();

  if (method === "POST" && path === "/v1/telegram/webhook") return webhook(request, env);


  if (method === "GET" && path === "/v1/admin/telegram/approved-requests") {
    if (!roleIsOwner(user)) return corsJson(request, env, { error: "forbidden" }, 403);
    const result = await env.DB.prepare(
      "SELECT r.id AS upload_request_id, r.catalog_item_id, r.catalog_entry_id, r.telegram_chat_id, " +
      "r.telegram_request_message_id, r.created_at, i.title AS item_title, i.content_type, e.title AS entry_title, " +
      "a.telegram_user_id AS approved_by_telegram_id, a.telegram_username, a.approved_at, " +
      "m.id AS media_asset_id, m.quality_label, m.telegram_message_id, m.file_name, m.mime_type, m.file_size_bytes " +
      "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
      "JOIN telegram_upload_approvals a ON a.upload_request_id = r.id " +
      "JOIN media_assets m ON m.upload_request_id = r.id AND m.status = 'pending' AND m.ingestion_status = 'queued' " +
      "LEFT JOIN catalog_entries e ON e.id = r.catalog_entry_id " +
      "ORDER BY a.approved_at ASC, m.quality_label ASC LIMIT 100"
    ).all();
    return corsJson(request, env, { items: result.results || [] });
  }

  const attachMatch = path.match(/^\/v1\/admin\/telegram\/approved-requests\/([a-f0-9-]{36})\/attach$/i);
  if (method === "POST" && attachMatch) {
    if (!roleIsOwner(user)) return corsJson(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await request.json(); } catch {
      return corsJson(request, env, { error: "invalid_json" }, 400);
    }
    const entryId = typeof body.catalog_entry_id === "string" ? body.catalog_entry_id : "";
    if (!/^[a-f0-9-]{36}$/i.test(entryId)) {
      return corsJson(request, env, { error: "catalog_entry_required" }, 400);
    }
    const requestId = attachMatch[1];
    const upload = await env.DB.prepare(
      "SELECT r.id, r.catalog_item_id, r.catalog_entry_id, i.content_type " +
      "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id WHERE r.id = ? LIMIT 1"
    ).bind(requestId).first();
    if (!upload) return corsJson(request, env, { error: "approved_upload_not_found" }, 404);
    const approval = await env.DB.prepare(
      "SELECT upload_request_id FROM telegram_upload_approvals WHERE upload_request_id = ? LIMIT 1"
    ).bind(requestId).first();
    if (!approval) return corsJson(request, env, { error: "telegram_approval_required" }, 403);
    const entry = await env.DB.prepare(
      "SELECT id, catalog_item_id, entry_type, status FROM catalog_entries WHERE id = ? LIMIT 1"
    ).bind(entryId).first();
    if (!entry) return corsJson(request, env, { error: "catalog_entry_not_found" }, 404);
    const compatible =
      entry.catalog_item_id === upload.catalog_item_id &&
      ((upload.content_type === "series" && entry.entry_type === "episode") ||
       (upload.content_type === "manga" && entry.entry_type === "chapter"));
    if (!compatible) return corsJson(request, env, { error: "catalog_entry_type_mismatch" }, 409);
    if (entry.status === "archived") return corsJson(request, env, { error: "catalog_entry_archived" }, 409);
    if (upload.catalog_entry_id && upload.catalog_entry_id !== entryId) {
      return corsJson(request, env, { error: "upload_already_assigned" }, 409);
    }
    const pending = await env.DB.prepare(
      "SELECT id FROM media_assets WHERE upload_request_id = ? AND status = 'pending' AND ingestion_status = 'queued' LIMIT 1"
    ).bind(requestId).first();
    if (!pending) return corsJson(request, env, { error: "approved_media_not_pending" }, 409);
    const now = new Date().toISOString();
    const results = await env.DB.batch([
      env.DB.prepare(
        "UPDATE upload_requests SET catalog_entry_id = ?, updated_at = ? WHERE id = ? AND (catalog_entry_id IS NULL OR catalog_entry_id = ?)"
      ).bind(entryId, now, requestId, entryId),
      env.DB.prepare(
        "UPDATE media_assets SET catalog_entry_id = ?, updated_at = ? WHERE upload_request_id = ? AND status = 'pending' AND ingestion_status = 'queued'"
      ).bind(entryId, now, requestId)
    ]);
    if ((results[0]?.meta?.changes ?? 0) !== 1 || (results[1]?.meta?.changes ?? 0) < 1) {
      return corsJson(request, env, { error: "approved_upload_attach_conflict" }, 409);
    }
    await env.DB.prepare(
      "INSERT INTO audit_events (id, actor_staff_id, action, entity_type, entity_id, metadata_json, created_at) " +
      "VALUES (?, ?, 'telegram.upload_request.attached_to_slot', 'upload_request', ?, ?, ?)"
    ).bind(crypto.randomUUID(), user.id || null, requestId,
      JSON.stringify({ catalog_entry_id: entryId }), now).run();
    return corsJson(request, env, {
      upload_request_id: requestId, catalog_entry_id: entryId,
      status: "attached", media_assets_updated: results[1]?.meta?.changes ?? 0
    });
  }

  const indexedMatch = path.match(/^\/v1\/admin\/telegram\/media\/([a-f0-9-]{36})\/indexed$/i);
  if (method === "POST" && indexedMatch) {
    if (!roleIsOwner(user)) return corsJson(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await request.json(); } catch {
      return corsJson(request, env, { error: "invalid_json" }, 400);
    }
    const size = body.file_size_bytes;
    const fileName = typeof body.file_name === "string" ? body.file_name.trim() : "";
    const mimeType = typeof body.mime_type === "string" ? body.mime_type.trim().toLowerCase() : "";
    if (!Number.isSafeInteger(size) || size <= 0 ||
        (fileName && (fileName.length > 255 || /[\x00-\x1f]/.test(fileName))) ||
        (mimeType && (mimeType.length > 128 || !/^[a-z0-9.+-]+\/[a-z0-9.+-]+$/.test(mimeType)))) {
      return corsJson(request, env, { error: "invalid_index_metadata" }, 400);
    }

    const assetId = indexedMatch[1];
    const asset = await env.DB.prepare(
      "SELECT id, catalog_item_id, catalog_entry_id, quality_label, status, ingestion_status, " +
      "file_size_bytes, file_name, mime_type, replaces_media_asset_id " +
      "FROM media_assets WHERE id = ? LIMIT 1"
    ).bind(assetId).first();
    if (!asset) return corsJson(request, env, { error: "media_asset_not_found" }, 404);
    if (asset.status === "ready" && asset.ingestion_status === "imported") {
      return corsJson(request, env, { id: assetId, status: "ready", ingestion_status: "imported", already_indexed: true });
    }
    if (asset.status !== "pending" || !["queued", "imported"].includes(asset.ingestion_status)) {
      return corsJson(request, env, { error: "media_not_queued_for_indexing" }, 409);
    }
    if (asset.file_size_bytes && asset.file_size_bytes !== size) {
      return corsJson(request, env, { error: "telegram_file_size_mismatch" }, 409);
    }

    let previous = null;
    if (asset.replaces_media_asset_id) {
      previous = await env.DB.prepare(
        "SELECT id, catalog_item_id, catalog_entry_id, quality_label, status FROM media_assets WHERE id = ? LIMIT 1"
      ).bind(asset.replaces_media_asset_id).first();
      if (!previous || previous.status !== "ready" ||
          previous.catalog_item_id !== asset.catalog_item_id ||
          previous.catalog_entry_id !== asset.catalog_entry_id ||
          previous.quality_label !== asset.quality_label) {
        return corsJson(request, env, { error: "replacement_target_not_ready" }, 409);
      }
    }

    const now = new Date().toISOString();
    const statements = [];
    if (previous) {
      statements.push(env.DB.prepare(
        "UPDATE media_assets SET status = 'replaced', updated_at = ? WHERE id = ? AND status = 'ready'"
      ).bind(now, previous.id));
    }
    statements.push(env.DB.prepare(
      "UPDATE media_assets SET status = 'ready', ingestion_status = 'imported', ingested_at = ?, " +
      "ingested_file_size_bytes = ?, ingested_sha256 = NULL, file_size_bytes = ?, " +
      "file_name = COALESCE(?, file_name), mime_type = COALESCE(?, mime_type), updated_at = ? " +
      "WHERE id = ? AND status = 'pending' AND ingestion_status IN ('queued', 'imported')"
    ).bind(now, size, size, fileName || null, mimeType || null, now, assetId));
    try {
      const results = await env.DB.batch(statements);
      const updated = results[results.length - 1]?.meta?.changes ?? 0;
      const previousUpdated = previous ? (results[0]?.meta?.changes ?? 0) : 1;
      if (updated !== 1 || previousUpdated !== 1) {
        return corsJson(request, env, { error: "media_index_conflict" }, 409);
      }
    } catch {
      return corsJson(request, env, { error: "ready_quality_conflict" }, 409);
    }
    await env.DB.prepare(
      "INSERT INTO audit_events (id, actor_staff_id, action, entity_type, entity_id, metadata_json, created_at) " +
      "VALUES (?, ?, 'telegram.media.indexed', 'media_asset', ?, ?, ?)"
    ).bind(
      crypto.randomUUID(), user.id, assetId,
      JSON.stringify({ file_size_bytes: size, replacement_of: previous?.id || null }),
      now
    ).run();
    return corsJson(request, env, {
      id: assetId,
      status: "ready",
      ingestion_status: "imported",
      public_ready: true,
      replacement_of: previous?.id || null
    });
  }

  const importedMatch = path.match(/^\/v1\/admin\/telegram\/media\/([a-f0-9-]{36})\/imported$/i);
  if (method === "POST" && importedMatch) {
    if (!roleIsOwner(user)) return corsJson(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await request.json(); } catch {
      return corsJson(request, env, { error: "invalid_json" }, 400);
    }
    const size = body.file_size_bytes;
    const digest = body.sha256;
    if (!Number.isSafeInteger(size) || size <= 0 ||
        typeof digest !== "string" || !/^[a-f0-9]{64}$/i.test(digest)) {
      return corsJson(request, env, { error: "invalid_import_metadata" }, 400);
    }
    const assetId = importedMatch[1];
    const asset = await env.DB.prepare(
      "SELECT id, status, ingestion_status, file_size_bytes FROM media_assets WHERE id = ? LIMIT 1"
    ).bind(assetId).first();
    if (!asset || asset.status !== "pending") {
      return corsJson(request, env, { error: "pending_media_not_found" }, 404);
    }
    if (asset.file_size_bytes && asset.file_size_bytes !== size) {
      return corsJson(request, env, { error: "imported_file_size_mismatch" }, 409);
    }
    if (asset.ingestion_status === "imported") {
      return corsJson(request, env, { id: assetId, ingestion_status: "imported", already_imported: true });
    }
    if (asset.ingestion_status !== "queued") {
      return corsJson(request, env, { error: "media_not_queued_for_ingestion" }, 409);
    }
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE media_assets SET ingestion_status = 'imported', ingested_at = ?, ingested_file_size_bytes = ?, ingested_sha256 = ?, updated_at = ? WHERE id = ? AND status = 'pending' AND ingestion_status = 'queued'"
    ).bind(now, size, digest.toLowerCase(), now, assetId).run();
    return corsJson(request, env, { id: assetId, ingestion_status: "imported", public_ready: false });
  }

  if (path === "/v1/admin/telegram/status" || path === "/v1/admin/telegram/webhook/register") {
    if (!roleIsOwner(user)) return corsJson(request, env, { error: "forbidden" }, 403);
    if (!env.TELEGRAM_BOT_TOKEN) return corsJson(request, env, { error: "telegram_bot_not_configured" }, 503);

    if (method === "GET" && path.endsWith("/status")) {
      try {
        const info = await telegramApi(env, "getWebhookInfo");
        const owner = env.DB ? await env.DB.prepare(
          "SELECT telegram_user_id, storage_chat_id, storage_invite_link, created_at FROM platform_owner WHERE singleton = 1 LIMIT 1"
        ).first() : null;
        let botIsChannelAdmin = null;
        if (owner?.storage_chat_id) {
          try {
            const botInfo = await telegramApi(env, "getMe");
            const member = await telegramApi(env, "getChatMember", {
              chat_id: owner.storage_chat_id,
              user_id: botInfo.id
            });
            botIsChannelAdmin = ["administrator", "creator"].includes(member?.status);
          } catch {
            botIsChannelAdmin = false;
          }
        }
        return corsJson(request, env, {
          owner_channel_configured: Boolean(owner?.storage_chat_id),
          owner_telegram_id: owner?.telegram_user_id || null,
          storage_chat_id: owner?.storage_chat_id || null,
          owner_storage_invite_link: owner?.storage_invite_link || null,
          owner_created_at: owner?.created_at || null,
          bot_is_channel_admin: botIsChannelAdmin,
          url_configured: Boolean(info.url),
          webhook_matches_expected_url: Boolean(
            info.url && env.TELEGRAM_WEBHOOK_URL && info.url === env.TELEGRAM_WEBHOOK_URL
          ),
          pending_update_count: info.pending_update_count || 0,
          last_error_date: info.last_error_date || null,
          last_error_message: info.last_error_message || null
        });
      } catch {
        return corsJson(request, env, { error: "telegram_api_unavailable" }, 502);
      }
    }

    if (method === "POST" && path.endsWith("/register")) {
      if (!env.TELEGRAM_WEBHOOK_SECRET || !env.TELEGRAM_WEBHOOK_URL) {
        return corsJson(request, env, { error: "telegram_webhook_configuration_missing" }, 503);
      }
      try {
        const result = await telegramApi(env, "setWebhook", {
          url: env.TELEGRAM_WEBHOOK_URL,
          secret_token: env.TELEGRAM_WEBHOOK_SECRET,
          allowed_updates: ["channel_post", "edited_channel_post", "callback_query", "chat_join_request"]
        });
        return corsJson(request, env, { ok: result === true });
      } catch {
        return corsJson(request, env, { error: "telegram_webhook_registration_failed" }, 502);
      }
    }
  }

  return null;
}
