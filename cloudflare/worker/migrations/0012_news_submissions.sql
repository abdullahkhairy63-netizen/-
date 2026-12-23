CREATE TABLE IF NOT EXISTS news_submissions (
  id TEXT PRIMARY KEY,
  upload_request_id TEXT NOT NULL REFERENCES upload_requests(id),
  telegram_chat_id TEXT NOT NULL,
  telegram_message_id TEXT NOT NULL,
  submitted_by_telegram_id TEXT,
  submitted_by_username TEXT,
  title TEXT NOT NULL,
  content TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','approved','verified','published','rejected')),
  verified_by TEXT REFERENCES staff(id),
  verified_at TEXT,
  published_by TEXT REFERENCES staff(id),
  published_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (telegram_chat_id, telegram_message_id),
  UNIQUE (upload_request_id)
);
CREATE INDEX IF NOT EXISTS news_submissions_status_created_idx
ON news_submissions(status, created_at);
