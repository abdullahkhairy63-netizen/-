import { createClient } from "npm:@supabase/supabase-js@2";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
});

async function telegram(token: string, method: string, payload: Record<string, unknown>) {
  const response = await fetch(`https://api.telegram.org/bot${token}/${method}`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload),
  });
  const result = await response.json().catch(() => null);
  if (!response.ok || result?.ok !== true) throw new Error("telegram_api_error");
  return result.result;
}

function constantTimeEqual(a: string, b: string): boolean {
  const encoder = new TextEncoder();
  const aa = encoder.encode(a), bb = encoder.encode(b);
  let diff = aa.length ^ bb.length;
  for (let i = 0; i < Math.max(aa.length, bb.length); i++) diff |= (aa[i] ?? 0) ^ (bb[i] ?? 0);
  return diff === 0;
}

function mediaFromMessage(message: Record<string, any>) {
  const video = message.video;
  const animation = message.animation;
  const audio = message.audio;
  const voice = message.voice;
  const videoNote = message.video_note;
  const document = message.document;
  const sticker = message.sticker;
  const photos = Array.isArray(message.photo) ? message.photo : [];
  const photo = photos.length ? photos[photos.length - 1] : null;
  const media = video ?? animation ?? audio ?? voice ?? videoNote ?? document ?? sticker ?? photo;
  let kind = "text";
  if (video || videoNote) kind = "video";
  else if (animation) kind = "animation";
  else if (audio) kind = "audio";
  else if (voice) kind = "voice";
  else if (photo) kind = "photo";
  else if (document) kind = String(document.mime_type ?? "").startsWith("video/") ? "video" : "document";
  else if (sticker) kind = "other";
  const caption = String(message.caption ?? message.text ?? "").trim();
  const captionQuality = (caption + " " + String(media?.file_name ?? "")).match(/(?:^|\b)(360|480|720|1080|1440|2160)\s*p(?:\b|$)/i)?.[1];
  const knownHeights = [360, 480, 720, 1080, 1440, 2160];
  const heightQuality = knownHeights.includes(Number(media?.height)) ? String(media.height) : undefined;
  // Prefer Telegram's actual video dimensions over a possibly incorrect caption or filename.\n  const quality = heightQuality ?? captionQuality;
  return {
    kind,
    title: caption.split(/\r?\n/)[0]?.trim() || String(media?.file_name ?? "محتوى جديد"),
    content: caption.slice(0, 12000),
    metadata: {
      ...(quality ? { quality_label: quality + "p" } : {}),
      ...(media?.file_size != null ? { file_size_bytes: media.file_size } : {}),
      ...(media?.mime_type ? { mime_type: String(media.mime_type).slice(0, 120) } : {}),
      ...(media?.file_name ? { file_name: String(media.file_name).slice(0, 240) } : {}),
      ...(media?.duration != null ? { duration_seconds: media.duration } : {}),
      ...(media?.width != null ? { width: media.width } : {}),
      ...(media?.height != null ? { height: media.height } : {}),
      ...(media?.file_unique_id ? { file_unique_id: String(media.file_unique_id).slice(0, 160) } : {}),
      ...(message.media_group_id ? { media_group_id: String(message.media_group_id).slice(0, 120) } : {}),
      telegram_message_id: Number(message.message_id),
      ...(message.media_group_id ? { media_group_order: Number(message.message_id) } : {}),
      ...(videoNote ? { media_subtype: "video_note" } : {}),
      ...(sticker?.emoji ? { sticker_emoji: String(sticker.emoji).slice(0, 16) } : {}),
    },
  };
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const webhookSecret = Deno.env.get("TELEGRAM_WEBHOOK_SECRET") ?? "";
  const suppliedSecret = request.headers.get("x-telegram-bot-api-secret-token") ?? "";
  if (!webhookSecret) return json({ error: "telegram_not_configured" }, 503);
  if (!constantTimeEqual(suppliedSecret, webhookSecret)) return json({ error: "unauthorized" }, 401);

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!supabaseUrl || !serviceKey) return json({ error: "database_not_configured" }, 503);
  const db = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  let update: Record<string, any>;
  try {
    const raw = await request.text();
    if (new TextEncoder().encode(raw).length > 64 * 1024) return json({ error: "payload_too_large" }, 413);
    update = JSON.parse(raw);
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!Number.isSafeInteger(update.update_id)) return json({ ok: true, ignored: true });

  const message = update.channel_post;
  const callback = update.callback_query;
  const { data: firstDelivery, error: insertError } = await db.rpc("begin_telegram_update", {
    p_update_id: update.update_id,
    p_update_type: message ? "channel_post" : callback ? "callback_query" : "other",
  });
  if (insertError) return json({ error: "update_store_failed" }, 503);
  if (firstDelivery !== true) return json({ ok: true, duplicate: true });

  try {
    const { data: storage, error: storageError } = await db.from("telegram_storage_config")
      .select("chat_id,bot_verified_at").eq("singleton", true).maybeSingle();
    if (storageError) throw new Error("storage_config_read_failed");

    const callbackChatId = String(callback?.message?.chat?.id ?? "");
    const botToken = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
    if (callback) {
      if (!storage?.chat_id || !storage.bot_verified_at || callbackChatId !== storage.chat_id ||
          !/^tc_upload_done:[0-9a-f-]{36}$/i.test(String(callback.data ?? "")) || !botToken) {
        await db.rpc("finish_telegram_update", {
          p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
        });
        return json({ ok: true, ignored: true });
      }
      const callbackUserId = Number(callback.from?.id);
      if (!Number.isSafeInteger(callbackUserId)) {
        await db.rpc("finish_telegram_update", {
          p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
        });
        return json({ ok: true, ignored: true });
      }
      const member = await telegram(botToken, "getChatMember", {
        chat_id: callbackChatId, user_id: callbackUserId,
      }) as Record<string, any>;
      if (!["administrator", "creator"].includes(String(member.status))) {
        await fetch(`https://api.telegram.org/bot${botToken}/answerCallbackQuery`, {
          method: "POST", headers: { "content-type": "application/json" },
          body: JSON.stringify({ callback_query_id: callback.id, text: "زر إنهاء الرفع متاح لمشرفي القناة فقط.", show_alert: true }),
        });
        await db.rpc("finish_telegram_update", {
          p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
        });
        return json({ ok: true, ignored: true });
      }
      const requestId = String(callback.data).slice("tc_upload_done:".length);
      const { data: completed, error: completeError } = await db.rpc("complete_telegram_upload_request", {
        p_chat_id: callbackChatId, p_request_id: requestId,
      });
      if (completeError) throw new Error("upload_completion_failed");
      if (!completed?.accepted) {
        await fetch(`https://api.telegram.org/bot${botToken}/answerCallbackQuery`, {
          method: "POST", headers: { "content-type": "application/json" },
          body: JSON.stringify({ callback_query_id: callback.id,
            text: completed?.reason === "no_submissions" ? "ارفع ملفًا واحدًا على الأقل أولًا." : "هذا الطلب لم يعد مفتوحًا.",
            show_alert: true }),
        });
      } else {
        const qualities = Array.isArray(completed.qualities) && completed.qualities.length
          ? completed.qualities.join("، ") : "لم تُحدد جودة في وصف الملفات";
        const summary = `تم استلام ${completed.submission_count} ملف. الجودات المتاحة: ${qualities}. أُرسل الطلب للمراجعة داخل التطبيق.`;
        await fetch(`https://api.telegram.org/bot${botToken}/editMessageText`, {
          method: "POST", headers: { "content-type": "application/json" },
          body: JSON.stringify({ chat_id: callbackChatId,
            message_id: callback.message.message_id, text: summary,
            reply_markup: { inline_keyboard: [] } }),
        });
        await fetch(`https://api.telegram.org/bot${botToken}/answerCallbackQuery`, {
          method: "POST", headers: { "content-type": "application/json" },
          body: JSON.stringify({ callback_query_id: callback.id, text: "تم إرسال المحتوى للمراجعة." }),
        });
      }
      await db.rpc("finish_telegram_update", {
        p_update_id: update.update_id, p_status: completed?.accepted ? "processed" : "ignored", p_error_code: null,
      });
      return json({ ok: true, upload_completed: Boolean(completed?.accepted), reason: completed?.reason ?? null });
    }
    if (!message) {
      await db.rpc("finish_telegram_update", {
        p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
      });
      return json({ ok: true, ignored: true });
    }

    const chatId = String(message.chat?.id ?? "");
    if (!storage?.chat_id || !storage.bot_verified_at || chatId !== storage.chat_id || message.from?.is_bot === true) {
      await db.rpc("finish_telegram_update", {
        p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
      });
      return json({ ok: true, ignored: true });
    }

    const text = String(message.text ?? message.caption ?? "").trim();
    const doneCommand = /^\/done(?:@\w+)?(?:\s|$)/i.test(text);
    const doneMatch = text.match(/^\/done(?:@\w+)?\s+([0-9a-f-]{36})$/i);
    if (doneCommand && !doneMatch) {
      if (botToken) {
        await fetch(`https://api.telegram.org/bot${botToken}/sendMessage`, {
          method: "POST", headers: { "content-type": "application/json" },
          body: JSON.stringify({ chat_id: chatId, text: "اضغط زر تم الرفع في رسالة الطلب، أو استخدم /done متبوعًا برمز الطلب كاملًا." }),
        });
      }
      await db.rpc("finish_telegram_update", {
        p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
      });
      return json({ ok: true, ignored: true });
    }
    if (doneMatch) {
      if (!botToken) throw new Error("telegram_bot_not_configured");
      const { data: completed, error: completeError } = await db.rpc("complete_telegram_upload_request", {
        p_chat_id: chatId, p_request_id: doneMatch[1],
      });
      if (completeError) throw new Error("upload_completion_failed");
      if (completed?.accepted) {
        const qualities = Array.isArray(completed.qualities) && completed.qualities.length
          ? completed.qualities.join("، ") : "لم تُحدد جودة في وصف الملفات";
        await fetch(`https://api.telegram.org/bot${botToken}/editMessageText`, {
          method: "POST", headers: { "content-type": "application/json" },
          body: JSON.stringify({ chat_id: chatId, message_id: completed.request_message_id,
            text: `تم استلام ${completed.submission_count} ملف. الجودات المتاحة: ${qualities}. أُرسل الطلب للمراجعة داخل التطبيق.` }),
        });
      }
      await db.rpc("finish_telegram_update", {
        p_update_id: update.update_id, p_status: completed?.accepted ? "processed" : "ignored", p_error_code: null,
      });
      return json({ ok: true, upload_completed: Boolean(completed?.accepted), reason: completed?.reason ?? null });
    }

    const parsed = mediaFromMessage(message);
    if (!parsed.content && parsed.kind === "text") {
      await db.rpc("finish_telegram_update", {
        p_update_id: update.update_id, p_status: "ignored", p_error_code: null,
      });
      return json({ ok: true, ignored: true });
    }

    const { data, error } = await db.rpc("ingest_telegram_submission_for_active_request", {
      p_submission_chat_id: chatId,
      p_submission_message_id: Number(message.message_id),
      p_title: parsed.title,
      p_content: parsed.content,
      p_submitter_id: String(message.from?.id ?? message.sender_chat?.id ?? ""),
      p_submitter_username: message.from?.username ?? null,
      p_media_kind: parsed.kind,
      p_media_metadata: parsed.metadata,
    });
    if (error) throw new Error("content_ingest_failed");

    await db.rpc("finish_telegram_update", {
      p_update_id: update.update_id,
      p_status: data?.accepted ? "processed" : "ignored",
      p_error_code: null,
    });
    return json({
      ok: true,
      accepted: Boolean(data?.accepted),
      duplicate: Boolean(data?.duplicate),
      reason: data?.reason ?? null,
    });
  } catch {
    await db.rpc("finish_telegram_update", {
      p_update_id: update.update_id, p_status: "failed", p_error_code: "processing_failed",
    });
    return json({ error: "processing_failed" }, 500);
  }
});
