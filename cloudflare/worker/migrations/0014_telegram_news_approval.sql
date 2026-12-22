-- Telegram-channel news submissions stay hidden until an authorized bot approval.
CREATE TABLE IF NOT EXISTS telegram_news_submissions (
  id TEXT PRIMARY KEY,
  catalog_item_id TEXT NOT NULL UNIQUE REFERENCES catalog_items(id) ON DELETE CASCADE,
  source_chat_id TEXT NOT NULL,
  source_message_id TEXT NOT NULL,
  approval_chat_id TEXT,
  approval_message_id TEXT,
  source_entities_json TEXT NOT NULL DEFAULT '[]',
  source_media_kind TEXT,
  source_mime_type TEXT,
  source_file_id TEXT,
  status TEXT NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending', 'approved', 'rejected')),
  submitted_at TEXT NOT NULL,
  approved_at TEXT,
  approved_by_telegram_user_id TEXT,
  UNIQUE(source_chat_id, source_message_id)
);

CREATE INDEX IF NOT EXISTS idx_telegram_news_status
ON telegram_news_submissions(status, submitted_at DESC);
