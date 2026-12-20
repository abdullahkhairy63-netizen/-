-- Exactly one platform owner, tied to the Telegram account that created the private storage channel.
CREATE TABLE IF NOT EXISTS platform_owner (
  singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
  staff_id TEXT NOT NULL UNIQUE REFERENCES staff(id) ON DELETE RESTRICT,
  telegram_user_id TEXT NOT NULL UNIQUE,
  storage_chat_id TEXT NOT NULL UNIQUE,
  storage_invite_link TEXT NOT NULL,
  created_at TEXT NOT NULL
);
