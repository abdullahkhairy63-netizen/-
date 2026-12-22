-- Telegram news are staged separately from media uploads.
CREATE TABLE telegram_news_submissions (
  id TEXT PRIMARY KEY,
  chat_id TEXT NOT NULL,
  source_message_id TEXT NOT NULL,
  approval_message_id TEXT,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','published')),
  catalog_item_id TEXT,
  approved_by TEXT,
  created_at TEXT NOT NULL,
  UNIQUE(chat_id, source_message_id)
);
CREATE INDEX telegram_news_pending ON telegram_news_submissions(status, created_at);
