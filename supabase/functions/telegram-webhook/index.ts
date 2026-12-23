import { createClient } from "npm:@supabase/supabase-js@2";

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });

function constantTimeEqual(a: string, b: string): boolean {
  const encoder = new TextEncoder();
  const aa = encoder.encode(a);
  const bb = encoder.encode(b);
  let diff = aa.length ^ bb.length;
  const length = Math.max(aa.length, bb.length);
  for (let i = 0; i < length; i++) diff |= (aa[i] ?? 0) ^ (bb[i] ?? 0);
  return diff === 0;
}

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

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const webhookSecret = Deno.env.get("TELEGRAM_WEBHOOK_SECRET") ?? "";
  const botToken = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
  const newsChatId = Deno.env.get("TELEGRAM_NEWS_CHAT_ID") ?? "";
  const approvers = new Set(
    (Deno.env.get("TELEGRAM_APPROVER_IDS") ?? "").split(",").map((v) => v.trim()).filter(Boolean),
  );
  const suppliedSecret = request.headers.get("x-telegram-bot-api-secret-token") ?? "";
  if (!webhookSecret || !botToken || !newsChatId) return json({ error: "telegram_not_configured" }, 503);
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

  const message = update.channel_post ?? update.edited_channel_post;
  const callback = update.callback_query;
  const updateType = callback ? "callback_query" : message ? "channel_post" : "other";
  const { error: insertError } = await db.schema("content_workflow").from("telegram_updates")
    .insert({ update_id: update.update_id, update_type: updateType, processing_status: "received" });
  if (insertError?.code === "23505") return json({ ok: true, duplicate: true });
  if (insertError) return json({ error: "update_store_failed" }, 503);

  try {
    if (message) {
      const chatId = String(message.chat?.id ?? "");
      const replyId = Number(message.reply_to_message?.message_id);
      const textValue = String(message.text ?? message.caption ?? "").trim();
      if (chatId !== newsChatId || !Number.isSafeInteger(replyId) || !textValue) {
        await db.schema("content_workflow").from("telegram_updates")
          .update({ processing_status: "ignored", processed_at: new Date().toISOString() })
          .eq("update_id", update.update_id);
        return json({ ok: true, ignored: true });
      }

      const lines = textValue.split(/\r?\n/);
      const title = (lines[0] || "خبر جديد").trim().slice(0, 180);
      const { data, error } = await db.rpc("ingest_telegram_news_submission", {
        p_request_chat_id: chatId,
        p_request_message_id: replyId,
        p_submission_chat_id: chatId,
        p_submission_message_id: Number(message.message_id),
        p_title: title,
        p_content: textValue.slice(0, 12000),
        p_submitter_id: String(message.from?.id ?? ""),
        p_submitter_username: message.from?.username ?? null,
      });
      if (error) throw new Error("news_ingest_failed");
      await db.schema("content_workflow").from("telegram_updates")
        .update({ processing_status: data?.accepted ? "processed" : "ignored", processed_at: new Date().toISOString() })
        .eq("update_id", update.update_id);
      return json({ ok: true, news_received: Boolean(data?.accepted), duplicate: Boolean(data?.duplicate) });
    }

    if (callback?.data && String(callback.data).startsWith("tc_news_done:")) {
      const query = callback;
      const senderId = String(query.from?.id ?? "");
      const message = query.message;
      const chatId = String(message?.chat?.id ?? "");
      const requestMessageId = Number(message?.message_id);
      const match = String(query.data).match(/^tc_news_done:([a-f0-9-]{36})$/i);
      let approved = false;
      let answer = "الطلب غير صالح أو انتهت صلاحيته.";
      if (!approvers.has(senderId)) {
        answer = "غير مصرح لك باعتماد الطلب.";
      } else if (chatId === newsChatId && match && Number.isSafeInteger(requestMessageId)) {
        const { data, error } = await db.rpc("approve_telegram_news_request", {
          p_request_id: match[1],
          p_request_chat_id: chatId,
          p_request_message_id: requestMessageId,
          p_approver_id: senderId,
          p_approver_username: query.from?.username ?? null,
          p_update_id: update.update_id,
        });
        if (error) throw new Error("news_approval_failed");
        approved = Boolean(data?.approved);
        answer = approved
          ? "تم اعتماد الخبر للمراجعة. لم يتم التحقق منه أو نشره."
          : "لا يوجد محتوى مستلم لهذا الطلب بعد.";
      }
      await telegram(botToken, "answerCallbackQuery", {
        callback_query_id: query.id,
        text: answer,
        show_alert: !approved,
      }).catch(() => null);
      if (approved) {
        await telegram(botToken, "editMessageReplyMarkup", {
          chat_id: chatId,
          message_id: requestMessageId,
          reply_markup: { inline_keyboard: [] },
        }).catch(() => null);
      }
      await db.schema("content_workflow").from("telegram_updates")
        .update({ processing_status: approved ? "processed" : "ignored", processed_at: new Date().toISOString() })
        .eq("update_id", update.update_id);
      return json({ ok: true, approved });
    }

    await db.schema("content_workflow").from("telegram_updates")
      .update({ processing_status: "ignored", processed_at: new Date().toISOString() })
      .eq("update_id", update.update_id);
    return json({ ok: true, ignored: true });
  } catch {
    await db.schema("content_workflow").from("telegram_updates")
      .update({ processing_status: "failed", error_code: "processing_failed" })
      .eq("update_id", update.update_id);
    return json({ error: "processing_failed" }, 500);
  }
});