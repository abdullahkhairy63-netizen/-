-- Bind each staff application to a Telegram account proven through a one-time bot deep-link challenge.
ALTER TABLE staff ADD COLUMN telegram_user_id TEXT;
ALTER TABLE staff ADD COLUMN telegram_username TEXT;
ALTER TABLE staff_requests ADD COLUMN telegram_user_id TEXT;
ALTER TABLE staff_requests ADD COLUMN telegram_username TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS idx_staff_telegram_user
ON staff(telegram_user_id) WHERE telegram_user_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idx_pending_staff_request_telegram_user
ON staff_requests(telegram_user_id) WHERE status = 'pending' AND telegram_user_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS telegram_identity_challenges (
  id TEXT PRIMARY KEY,
  token_hash TEXT NOT NULL UNIQUE,
  purpose TEXT NOT NULL CHECK (purpose IN ('staff_request')),
  status TEXT NOT NULL CHECK (status IN ('pending', 'verified', 'consumed', 'expired')),
  telegram_user_id TEXT,
  telegram_username TEXT,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  verified_at TEXT,
  consumed_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_telegram_identity_challenge_expiry
ON telegram_identity_challenges(status, expires_at);
