// Channel posts are staged, never published until an authorized approver clicks.
async function api(env, method, payload) {
  const res = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(payload)
  });
  const data = await res.json();
  if (!res.ok || !data.ok) throw new Error("telegram_news_api_failed");
  return data.result;
}

export async function handleNewsUpdate(update, env, approvers) {
  const chatId = String(env.TELEGRAM_NEWS_CHANNEL_ID || "").trim();
  if (!chatId) return null;
  const msg = update.channel_post;
  const query = update.callback_query;
  if (msg && String(msg.chat?.id) === chatId) {
    if (msg.reply_markup?.inline_keyboard?.some(row => row.some(button => String(button.callback_data || "").startsWith("tc_news:")))) return { ignored: true };
    // Text and captions are snapshotted. Edits require a new post and approval.
    const body = String(msg.text || msg.caption || "").trim();
    if (!body || body.length > 4096) return { ignored: true };
    const sourceId = String(msg.message_id);
    const now = new Date().toISOString();
    const title = body.split(/\n/)[0].slice(0, 160);
    await env.DB.prepare(
      "INSERT OR IGNORE INTO telegram_news_submissions (id, chat_id, source_message_id, title, body, created_at) VALUES (?, ?, ?, ?, ?, ?)"
    ).bind(crypto.randomUUID(), chatId, sourceId, title, body, now).run();
    const row = await env.DB.prepare(
      "SELECT id, approval_message_id, status FROM telegram_news_submissions WHERE chat_id = ? AND source_message_id = ?"
    ).bind(chatId, sourceId).first();
    if (!row || row.approval_message_id || row.status !== "pending") return { duplicate: true };
    const sent = await api(env, "sendMessage", {
      chat_id: chatId, text: "📰 خبر بانتظار الاعتماد\n" + body.slice(0, 3900),
      reply_parameters: { message_id: Number(sourceId) },
      reply_markup: { inline_keyboard: [[{ text: "✅ اعتماد ونشر الخبر", callback_data: "tc_news:" + row.id }]] }
    });
    await env.DB.prepare("UPDATE telegram_news_submissions SET approval_message_id = ? WHERE id = ? AND approval_message_id IS NULL")
      .bind(String(sent.message_id), row.id).run();
    return { staged: true };
  }
  const match = String(query?.data || "").match(/^tc_news:([a-f0-9-]{36})$/i);
  if (!match) return null;
  const sender = String(query.from?.id || "");
  const answer = async (text) => api(env, "answerCallbackQuery", { callback_query_id: query.id, text, show_alert: true }).catch(() => null);
  if (!approvers.has(sender) || String(query.message?.chat?.id) !== chatId) {
    await answer("غير مصرح لك بالاعتماد");
    return { denied: true };
  }
  const row = await env.DB.prepare(
    "SELECT id, title, body, status FROM telegram_news_submissions WHERE id = ? AND chat_id = ? AND approval_message_id = ?"
  ).bind(match[1], chatId, String(query.message?.message_id || "")).first();
  if (!row) { await answer("الطلب غير صالح"); return { denied: true }; }
  if (row.status === "published") { await answer("الخبر منشور بالفعل"); return { duplicate: true }; }
  const owner = await env.DB.prepare("SELECT staff_id FROM platform_owner WHERE singleton = 1").first();
  if (!owner?.staff_id) throw new Error("news_owner_not_configured");
  const now = new Date().toISOString();
  // Deterministic item ID makes retries safe; D1 batch is transactional.
  await env.DB.batch([
    env.DB.prepare("INSERT OR IGNORE INTO catalog_items (id, content_type, slug, title, synopsis, status, created_by, created_at, updated_at, published_at) VALUES (?, 'news', ?, ?, ?, 'published', ?, ?, ?, ?)")
      .bind(row.id, "telegram-news-" + row.id, row.title, row.body, owner.staff_id, now, now, now),
    env.DB.prepare("UPDATE telegram_news_submissions SET status = 'published', catalog_item_id = ?, approved_by = ? WHERE id = ? AND status = 'pending'")
      .bind(row.id, sender, row.id)
  ]);
  await answer("تم نشر الخبر");
  await api(env, "editMessageReplyMarkup", { chat_id: chatId, message_id: query.message.message_id, reply_markup: { inline_keyboard: [] } }).catch(() => null);
  return { published: true };
}
