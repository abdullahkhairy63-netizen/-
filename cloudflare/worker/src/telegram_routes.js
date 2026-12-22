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
function b64url(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

async function telegramApi(env, method, payload = {}) {
  const response = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload)
  });
  const result = await response.json().catch(() => null);
  if (!response.ok || result?.ok !== true) {
    throw new Error(`TELEGRAM_API_ERROR_${response.status}_${Number(result?.error_code) || 0}`);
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
  const value = String(text || "").toLowerCase();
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
  const match = String(query?.data || "").match(/^tc_news_(approve|reject):([a-f0-9-]{36})$/i);
  const chatId = String(query.message?.chat?.id || "");
  const messageId = String(query.message?.message_id || "");
  const senderId = String(query.from?.id || "");
  const newsChannelId = String(env.TELEGRAM_NEWS_CHANNEL_ID || "");
  const allowed = (await approvedTelegramUsers(env)).has(senderId);
  let accepted = false;
  let answer = "طلب الخبر غير متاح أو انتهت صلاحيته.";

  if (match && allowed && newsChannelId && chatId === newsChannelId) {
    const submission = await env.DB.prepare(
      "SELECT id, catalog_item_id, status FROM telegram_news_submissions " +
      "WHERE id = ? AND approval_chat_id = ? AND approval_message_id = ? AND status = 'pending' LIMIT 1"
    ).bind(match[2], chatId, messageId).first();

    if (submission) {
      const now = new Date().toISOString();
      const approved = match[1].toLowerCase() === "approve";
      const results = await env.DB.batch([
        env.DB.prepare(
          "UPDATE telegram_news_submissions SET status = ?, approved_at = ?, approved_by_telegram_user_id = ? " +
          "WHERE id = ? AND status = 'pending'"
        ).bind(approved ? "approved" : "rejected", approved ? now : null, approved ? senderId : null, submission.id),
        env.DB.prepare(
          "UPDATE catalog_items SET status = ?, published_at = ?, updated_at = ? " +
          "WHERE id = ? AND content_type = 'news' AND status = 'draft' " +
          "AND EXISTS (SELECT 1 FROM telegram_news_submissions WHERE id = ? AND status = ?)"
        ).bind(
          approved ? "published" : "archived", approved ? now : null, now,
          submission.catalog_item_id, submission.id, approved ? "approved" : "rejected"
        )
      ]);
      accepted = (results[0]?.meta?.changes ?? 0) === 1;
      answer = accepted
        ? (approved ? "تمت الموافقة ونُشر الخبر في التطبيق." : "تم رفض الخبر ولن يظهر في التطبيق.")
        : "تمت معالجة هذا الخبر بالفعل.";
      await telegramApi(env, "editMessageReplyMarkup", {
        chat_id: chatId, message_id: Number(messageId), reply_markup: { inline_keyboard: [] }
      }).catch(() => null);
    }
  } else if (!allowed) {
    answer = "غير مصرح لك باعتماد الأخبار.";
  }

  await telegramApi(env, "answerCallbackQuery", {
    callback_query_id: query.id, text: answer, show_alert: !accepted
  }).catch(() => null);
  await env.DB.prepare(
    "UPDATE telegram_updates SET processing_status = ?, processed_at = ? WHERE update_id = ?"
  ).bind(accepted ? "processed" : "ignored", new Date().toISOString(), update.update_id).run();
  return json({ ok: true, accepted });
}

async function ingestTelegramNewsPost(request, message, update, env) {
  const channelId = String(env.TELEGRAM_NEWS_CHANNEL_ID || "");
  if (!channelId || String(message.chat?.id || "") !== channelId || message.from?.is_bot) return null;
  if (channelId === await getStorageChatId(env)) return null;

  const body = String(message.text || message.caption || "").trim();
  if (!body) {
    await env.DB.prepare(
      "UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?"
    ).bind(new Date().toISOString(), update.update_id).run();
    return json({ ok: true, ignored: true, reason: "news_text_required" });
  }

  const sourceChatId = String(message.chat.id);
  const sourceMessageId = String(message.message_id);
  const existing = await env.DB.prepare(
    "SELECT id FROM telegram_news_submissions WHERE source_chat_id = ? AND source_message_id = ? LIMIT 1"
  ).bind(sourceChatId, sourceMessageId).first();
  if (existing) {
    await env.DB.prepare(
      "UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?"
    ).bind(new Date().toISOString(), update.update_id).run();
    return json({ ok: true, duplicate: true });
  }

  const id = crypto.randomUUID();
  const itemId = crypto.randomUUID();
  const now = new Date().toISOString();
  const firstLine = body.split(/\r?\n/).map(line => line.trim()).find(Boolean) || "خبر جديد";
  const title = firstLine.length > 180 ? firstLine.slice(0, 177) + "..." : firstLine;
  const slug = "news-" + itemId.replaceAll("-", "").slice(0, 24);
  const media = extractMedia(message);
  const posterUrl = media?.kind === "photo"
    ? new URL("/v1/news/" + slug + "/image", request.url).toString()
    : null;

  await env.DB.prepare(
    "INSERT INTO catalog_items (id, content_type, slug, title, synopsis, poster_url, status, created_at, updated_at) " +
    "VALUES (?, 'news', ?, ?, ?, ?, 'draft', ?, ?)"
  ).bind(itemId, slug, title, body, posterUrl, now, now).run();

  await env.DB.prepare(
    "INSERT INTO telegram_news_submissions " +
    "(id, catalog_item_id, source_chat_id, source_message_id, source_entities_json, source_media_kind, source_mime_type, source_file_id, status, submitted_at) " +
    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?)"
  ).bind(
    id, itemId, sourceChatId, sourceMessageId,
    JSON.stringify(message.entities || message.caption_entities || []),
    media?.kind || null, media?.mimeType || null, media?.file?.file_id || null, now
  ).run();

  try {
    const approvalMessage = await telegramApi(env, "sendMessage", {
      chat_id: channelId,
      text: "📰 طلب اعتماد خبر جديد\n\n" + title + "\n\nراجع المنشور الأصلي ثم اختر:",
      reply_parameters: { message_id: Number(sourceMessageId), allow_sending_without_reply: true },
      disable_web_page_preview: true,
      reply_markup: { inline_keyboard: [[
        { text: "✅ موافقة ونشر", callback_data: "tc_news_approve:" + id },
        { text: "❌ رفض", callback_data: "tc_news_reject:" + id }
      ]] }
    });
    await env.DB.prepare(
      "UPDATE telegram_news_submissions SET approval_chat_id = ?, approval_message_id = ? WHERE id = ? AND status = 'pending'"
    ).bind(String(approvalMessage.chat.id), String(approvalMessage.message_id), id).run();
  } catch (error) {
    console.error("Telegram news approval message failed", error instanceof Error ? error.message : "unknown");
    await env.DB.prepare(
      "UPDATE telegram_news_submissions SET status = 'rejected' WHERE id = ? AND status = 'pending'"
    ).bind(id).run();
    await env.DB.prepare(
      "UPDATE catalog_items SET status = 'archived', updated_at = ? WHERE id = ? AND status = 'draft'"
    ).bind(new Date().toISOString(), itemId).run();
    throw error;
  }

  await env.DB.prepare(
    "UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?"
  ).bind(new Date().toISOString(), update.update_id).run();
  return json({ ok: true, news_pending_approval: true });
}

async function processApprovalCallback(update, env) {
  const query = update.callback_query;
  const data = String(query?.data || "");
  const control = data.match(/^tc_(resume|cancel):([a-f0-9-]{36})$/i);
  if (control) {
    const chatId = String(query.message?.chat?.id || "");
    const allowed = (await approvedTelegramUsers(env)).has(String(query.from?.id || ""));
    const storageId = await getStorageChatId(env);
    let answer = "غير مصرح أو الطلب غير متاح.";
    if (allowed && chatId === storageId) {
      const row = await env.DB.prepare("SELECT id, telegram_request_message_id FROM upload_requests WHERE id = ? AND telegram_chat_id = ? AND status IN ('pending','collecting') LIMIT 1").bind(control[2], chatId).first();
      if (row && control[1].toLowerCase() === "cancel") {
        await env.DB.prepare("UPDATE upload_requests SET status = 'cancelled', updated_at = ? WHERE id = ? AND status IN ('pending','collecting')").bind(new Date().toISOString(), row.id).run();
        answer = "تم إلغاء الطلب السابق. يمكنك إنشاء طلب جديد من التطبيق.";
      } else if (row) {
        answer = "استكمل رفع الملفات واضغط تم في رسالة الطلب الأصلية.";
      }
    }
    await telegramApi(env, "answerCallbackQuery", { callback_query_id: query.id, text: answer, show_alert: true }).catch(() => null);
    await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?").bind(new Date().toISOString(), update.update_id).run();
    return json({ ok: true });
  }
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
      "SELECT r.id, r.status, r.expected_qualities_json, i.content_type FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id WHERE r.id = ? AND r.telegram_chat_id = ? AND r.telegram_request_message_id = ? LIMIT 1"
    ).bind(requestId, chatId, messageId).first();
    if (requestRow && ["pending", "collecting"].includes(requestRow.status)) {
      const assets = await env.DB.prepare(
        "SELECT id, quality_label, telegram_message_id, mime_type, file_name, source_kind FROM media_assets WHERE upload_request_id = ? AND status = 'pending' ORDER BY CAST(telegram_message_id AS INTEGER) ASC"
      ).bind(requestId).all();
      const files = assets.results || [];
      const mangaPdf = requestRow.content_type === "manga" && files.length === 1 &&
        (String(files[0].mime_type || "").toLowerCase() === "application/pdf" ||
          String(files[0].file_name || "").toLowerCase().endsWith(".pdf"));
      if (mangaPdf && files[0].quality_label === "غير محدد") {
        await env.DB.prepare(
          "UPDATE media_assets SET quality_label = 'PDF', updated_at = ? WHERE id = ? AND status = 'pending' AND quality_label = 'غير محدد'"
        ).bind(new Date().toISOString(), files[0].id).run();
        files[0].quality_label = "PDF";
      }
      if (requestRow.content_type === "manga" && files.length > 0 && !mangaPdf) {
        answer = "فصل المانجا لازم يكون ملف PDF واحد.";
        await telegramApi(env, "answerCallbackQuery", {
          callback_query_id: query.id, text: answer, show_alert: true
        }).catch(() => null);
        await env.DB.prepare(
          "UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?"
        ).bind(new Date().toISOString(), update.update_id).run();
        return json({ ok: true, awaiting_pdf: true });
      } else if (files.length === 3 && files.every(a => a.quality_label === "غير محدد")) {
        await env.DB.batch(files.map((a, i) => env.DB.prepare("UPDATE media_assets SET quality_label = ?, updated_at = ? WHERE id = ? AND status = 'pending' AND quality_label = 'غير محدد'").bind(["480p","720p","1080p"][i], new Date().toISOString(), a.id)));
        files.forEach((a,i) => a.quality_label = ["480p","720p","1080p"][i]);
      }
      if (files.length > 0 && files.length <= 2 && files.some(a => a.quality_label === "غير محدد")) {
        for (const a of files.filter(a => a.quality_label === "غير محدد")) {
          await telegramApi(env, "sendMessage", { chat_id: chatId, text: "اختار جودة الملف رقم " + a.telegram_message_id, reply_markup: { inline_keyboard: [[480,720,1080].map(q => ({text:q+"p",callback_data:"tc_quality:"+a.id+":"+q}))] } });
        }
        await telegramApi(env, "answerCallbackQuery", {callback_query_id:query.id,text:"اختار الجودة لكل ملف ثم اضغط تم تاني.",show_alert:true}).catch(()=>null);
        await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?").bind(new Date().toISOString(), update.update_id).run();
        return json({ok:true, awaiting_quality:true});
      }
      const receivedQualities = new Set(files.map(asset => asset.quality_label));
      let expectedQualities = [];
      try { expectedQualities = JSON.parse(requestRow.expected_qualities_json || "[]"); } catch { expectedQualities = []; }
      if (!Array.isArray(expectedQualities)) expectedQualities = [];
      const missingQualities = expectedQualities.filter(quality => !receivedQualities.has(quality));
      if (files.length > 0 && files.length <= 3 && files.every(a => a.quality_label !== "غير محدد") && missingQualities.length === 0) {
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

async function processPrivateCommand(update, env) {
  const message = update.message;
  const chat = message?.chat;
  const text = String(message?.text || "").trim();
  const firstToken = text.split(" ", 1)[0];
  const command = firstToken.startsWith("/") ? firstToken.slice(1).split("@", 1)[0].toLowerCase() : "";
  if (chat?.type !== "private" || !["start", "help"].includes(command)) return false;

  const startPayload = text.trim().split(" ").filter(Boolean)[1] || "";
  const staffChallenge = command === "start" ? startPayload.match(/^staff_([A-Za-z0-9_-]{20,32})$/) : null;
  if (staffChallenge) {
    const tokenHash = b64url(await sha256(staffChallenge[1]));
    const challenge = await env.DB.prepare(
      "SELECT id, status, expires_at FROM telegram_identity_challenges WHERE token_hash = ? AND purpose = 'staff_request' LIMIT 1"
    ).bind(tokenHash).first();
    let replyText;
    if (!challenge) {
      replyText = "رابط التحقق غير صالح أو انتهت صلاحيته. ارجع إلى التطبيق واطلب رابط تحقق جديدًا.";
    } else if (challenge.status === "verified" || challenge.status === "consumed") {
      replyText = "تم التحقق من حساب Telegram بالفعل. ارجع إلى التطبيق لإكمال طلب الانضمام.";
    } else if (challenge.status !== "pending" || Date.parse(challenge.expires_at) <= Date.now()) {
      await env.DB.prepare("UPDATE telegram_identity_challenges SET status = 'expired' WHERE id = ? AND status = 'pending'")
        .bind(challenge.id).run();
      replyText = "انتهت صلاحية رابط التحقق. ارجع إلى التطبيق واطلب رابطًا جديدًا.";
    } else {
      const verifiedAt = new Date().toISOString();
      const updated = await env.DB.prepare(
        "UPDATE telegram_identity_challenges SET status = 'verified', telegram_user_id = ?, telegram_username = ?, verified_at = ? WHERE id = ? AND status = 'pending' AND expires_at > ?"
      ).bind(
        String(message.from?.id || ""),
        typeof message.from?.username === "string" ? message.from.username : null,
        verifiedAt,
        challenge.id,
        verifiedAt
      ).run();
      if (updated.meta?.changes === 1) {
        replyText = "تم إثبات حساب Telegram بنجاح. ارجع إلى تطبيق المتحري الصغير واضغط متابعة التحقق لإرسال طلب المشرف.";
      } else {
        replyText = "تعذر تأكيد الرابط. اطلب رابط تحقق جديدًا من التطبيق.";
      }
    }
    await telegramApi(env, "sendMessage", { chat_id: chat.id, text: replyText, disable_web_page_preview: true });
    await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?")
      .bind(new Date().toISOString(), update.update_id).run();
    return true;
  }

  const reply = [
    "🕵️‍♂️ أهلًا بك في بوت TeleConnect — المتحري الصغير.", "",
    "البوت يستقبل ملفات الحلقات والأفلام والمانجا في قناة التخزين، ويستقبل الأخبار من قناة الأخبار المحددة لاعتمادها قبل ظهورها في التطبيق.", "",
    "طريقة الاستخدام:",
    "1) ينشئ المسؤول طلب رفع من تطبيق TeleConnect.",
    "2) ينشر البوت الطلب في قناة التخزين.",
    "3) ارفع الملف كرد مباشر على رسالة الطلب، واكتب الجودة في التعليق أو اسم الملف.",
    "4) اضغط تم؛ لو 3 ملفات تتوزع بالترتيب 480p ثم 720p ثم 1080p، ولو أقل اختار جودة كل ملف.", "",
    "الأوامر المتاحة:", "/start — بدء الاستخدام", "/help — عرض المساعدة", "",
    "ملاحظة: ارفع الملفات في قناة التخزين بعد الطلب، وليس في محادثة البوت."
  ].join(String.fromCharCode(10));
  await telegramApi(env, "sendMessage", { chat_id: chat.id, text: reply, disable_web_page_preview: true });
  await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'processed', processed_at = ? WHERE update_id = ?")
    .bind(new Date().toISOString(), update.update_id).run();
  return true;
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

  const insert = await env.DB.prepare(
    "INSERT OR IGNORE INTO telegram_updates (update_id, update_type, processing_status, received_at) VALUES (?, ?, 'received', ?)"
  ).bind(update.update_id, update.callback_query ? "callback_query" : update.message ? "message" : update.channel_post ? "channel_post" : update.edited_channel_post ? "edited_channel_post" : "other", new Date().toISOString()).run();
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
    if (update.callback_query) {
      if (String(update.callback_query.data || "").startsWith("tc_news_")) return await processNewsApprovalCallback(update, env);
      if (String(update.callback_query.data || "").startsWith("tc_quality:")) return await processQualityCallback(update, env);
      return await processApprovalCallback(update, env);
    }
    if (update.message && await processPrivateCommand(update, env)) return json({ ok: true, command_handled: true });
    const message = update.channel_post || update.edited_channel_post;
    if (message) {
      const newsResult = await ingestTelegramNewsPost(request, message, update, env);
      if (newsResult) return newsResult;
    }
    if (!message || !storageId || String(message.chat?.id) !== storageId) {
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
        .bind(new Date().toISOString(), update.update_id).run();
      return json({ ok: true, ignored: true });
    }

    const media = extractMedia(message);
    if (!media) {
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
        .bind(new Date().toISOString(), update.update_id).run();
      return json({ ok: true, ignored: true });
    }

    const requestRow = await env.DB.prepare(
      "SELECT id, catalog_item_id, catalog_entry_id, status FROM upload_requests " +
      "WHERE telegram_chat_id = ? AND status IN ('pending', 'collecting') AND telegram_request_message_id IS NOT NULL ORDER BY created_at ASC LIMIT 2"
    ).bind(String(message.chat.id)).all();
    const selected = requestRow.results?.length === 1 ? requestRow.results[0] : null;

    if (!selected) {
      await env.DB.prepare("UPDATE telegram_updates SET processing_status = 'ignored', processed_at = ? WHERE update_id = ?")
        .bind(new Date().toISOString(), update.update_id).run();
      return json({ ok: true, ignored: true, reason: "request_not_found" });
    }

    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    const quality = "غير محدد";
    await env.DB.prepare(
      "INSERT OR IGNORE INTO media_assets " +
      "(id, catalog_item_id, catalog_entry_id, upload_request_id, quality_label, container, duration_ms, file_size_bytes, " +
      "telegram_chat_id, telegram_message_id, telegram_file_id, telegram_file_unique_id, file_name, mime_type, source_kind, status, created_at, updated_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?, ?)"
    ).bind(
      id, selected.catalog_item_id, selected.catalog_entry_id, selected.id,
      quality, containerFrom(media.fileName), media.durationMs,
      Number.isFinite(media.file.file_size) ? media.file.file_size : null,
      String(message.chat.id), String(message.message_id),
      media.file.file_id || null, media.file.file_unique_id || null,
      media.fileName || null, media.mimeType || null, media.kind || "unknown", now, now
    ).run();

    await env.DB.prepare(
      "UPDATE upload_requests SET status = 'collecting', updated_at = ? WHERE id = ? AND status = 'pending'"
    ).bind(now, selected.id).run();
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

async function processQualityCallback(update, env) {
  const q = update.callback_query;
  const match = String(q.data || "").match(/^tc_quality:([a-f0-9-]{36}):(480|720|1080)$/i);
  const chatId = String(q.message?.chat?.id || "");
  let ok = false;
  if (match && chatId === await getStorageChatId(env) && (await approvedTelegramUsers(env)).has(String(q.from?.id || ""))) {
    const asset = await env.DB.prepare("SELECT m.id, m.upload_request_id FROM media_assets m JOIN upload_requests r ON r.id = m.upload_request_id WHERE m.id = ? AND m.status = 'pending' AND r.status IN ('pending','collecting') AND r.telegram_chat_id = ? LIMIT 1").bind(match[1], chatId).first();
    if (asset) {
      const result = await env.DB.prepare("UPDATE media_assets SET quality_label = ?, updated_at = ? WHERE id = ? AND status = 'pending' AND NOT EXISTS (SELECT 1 FROM media_assets WHERE upload_request_id = ? AND quality_label = ? AND status = 'pending' AND id != ?)").bind(match[2]+"p", new Date().toISOString(), asset.id, asset.upload_request_id, match[2]+"p", asset.id).run();
      ok = result.meta?.changes === 1;
    }
  }
  await telegramApi(env, "answerCallbackQuery", {callback_query_id:q.id,text:ok?"تم اختيار الجودة. اضغط تم في الطلب.":"تعذر الاختيار أو الجودة مستخدمة.",show_alert:!ok}).catch(()=>null);
  if (ok) await telegramApi(env, "editMessageReplyMarkup", {chat_id:chatId,message_id:q.message.message_id,reply_markup:{inline_keyboard:[]}}).catch(()=>null);
  await env.DB.prepare("UPDATE telegram_updates SET processing_status = ?, processed_at = ? WHERE update_id = ?").bind(ok?"processed":"ignored",new Date().toISOString(),update.update_id).run();
  return json({ok:true, quality_selected:ok});
}

export async function sendUploadRequestToTelegram(env, requestId) {
  const storageId = await getStorageChatId(env);
  if (!env.TELEGRAM_BOT_TOKEN || !storageId) {
    return { ok: false, reason: "not_configured" };
  }
  const row = await env.DB.prepare(
    "SELECT r.id, r.expected_qualities_json, r.notes, i.title AS item_title, i.content_type, " +
    "e.title AS entry_title, e.entry_type, e.season_number, e.entry_number " +
    "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
    "LEFT JOIN catalog_entries e ON e.id = r.catalog_entry_id WHERE r.id = ? LIMIT 1"
  ).bind(requestId).first();
  if (!row) return { ok: false, reason: "request_not_found" };

  const other = await env.DB.prepare("SELECT id FROM upload_requests WHERE id != ? AND telegram_chat_id = ? AND status IN ('pending','collecting') AND telegram_request_message_id IS NOT NULL LIMIT 1").bind(requestId, storageId).first();
  const current = await env.DB.prepare("SELECT telegram_request_message_id FROM upload_requests WHERE id = ? LIMIT 1").bind(requestId).first();
  const conflict = other || (current?.telegram_request_message_id ? { id: requestId } : null);
  if (conflict) {
    try {
      await telegramApi(env, "sendMessage", {
        chat_id: storageId,
        text: "⚠️ يوجد طلب رفع سابق مفتوح. استكمل رفع الملفات واضغط تم في رسالة الطلب الأصلية، أو ألغِ الطلب السابق.\nRequest ID: " + conflict.id,
        reply_markup: { inline_keyboard: [[
          { text: "▶️ استكمال الطلب السابق", callback_data: "tc_resume:" + conflict.id },
          { text: "❌ إلغاء الطلب السابق", callback_data: "tc_cancel:" + conflict.id }
        ]] }
      });
    } catch (error) {
      console.error("Telegram existing request notice failed", error instanceof Error ? error.message : "unknown");
      return {ok:false, reason:"telegram_send_failed"};
    }
    return {ok:false, reason:"another_upload_request_active"};
  }
  const expected = JSON.parse(row.expected_qualities_json || "[]");
  const lines = [
    "📥 TeleConnect | طلب رفع محتوى",
    `العنوان: ${row.item_title}`,
    `النوع: ${row.content_type}`,
    row.entry_title ? `العنصر: ${row.entry_title}` : null,
    row.season_number != null ? `الموسم: ${row.season_number}` : null,
    row.entry_number != null ? `الرقم: ${row.entry_number}` : null,
    row.content_type === "manga" ? "الملف المطلوب: PDF واحد للفصل" : `الجودات المطلوبة: ${expected.length ? expected.join("، ") : "أي جودة متاحة"}`,
    row.notes ? `ملاحظات: ${row.notes}` : null,
    `Request ID: ${row.id}`,
    "ارفع الملفات عادي في القناة بعد الطلب، ثم اضغط تم. لا تحتاج للرد أو كتابة الجودة. عند رفع 3 ملفات يكون الترتيب 480p، 720p، 1080p."
  ].filter(Boolean);

  try {
    const sent = await telegramApi(env, "sendMessage", {
      chat_id: storageId,
      text: lines.join("\n"),
      disable_web_page_preview: true,
      reply_markup: { inline_keyboard: [[{ text: "✅ تم — اعتماد الملفات والسماح بالسحب", callback_data: `tc_done:${requestId}` }]] }
    });
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE upload_requests SET telegram_chat_id = ?, telegram_request_message_id = ?, status = 'collecting', updated_at = ? WHERE id = ?"
    ).bind(String(sent.chat.id), String(sent.message_id), now, requestId).run();
    return { ok: true, message_id: sent.message_id };
  } catch (error) {
    console.error("Telegram upload notification failed", error instanceof Error ? error.message : "unknown");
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
      "r.telegram_request_message_id, r.created_at, a.telegram_user_id AS approved_by_telegram_id, " +
      "a.telegram_username, a.approved_at, m.id AS media_asset_id, m.quality_label, m.telegram_message_id, " +
      "m.file_name, m.mime_type, m.file_size_bytes " +
      "FROM upload_requests r JOIN telegram_upload_approvals a ON a.upload_request_id = r.id " +
      "JOIN media_assets m ON m.upload_request_id = r.id AND m.status = 'pending' AND m.ingestion_status = 'queued' " +
      "ORDER BY a.approved_at ASC, m.quality_label ASC LIMIT 100"
    ).all();
    return corsJson(request, env, { items: result.results || [] });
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
          allowed_updates: ["message", "channel_post", "edited_channel_post", "callback_query"]
        });
        return corsJson(request, env, { ok: result === true });
      } catch {
        return corsJson(request, env, { error: "telegram_webhook_registration_failed" }, 502);
      }
    }
  }

  return null;
}
