-- A Telegram "Done" callback is the mandatory authorization gate before any
-- TeleDrive/TDLib pull. This is separate from publication/readiness.
CREATE TABLE IF NOT EXISTS telegram_upload_approvals (
  upload_request_id TEXT PRIMARY KEY REFERENCES upload_requests(id) ON DELETE CASCADE,
  telegram_user_id TEXT NOT NULL,
  telegram_username TEXT,
  telegram_message_id TEXT NOT NULL,
  approved_at TEXT NOT NULL,
  telegram_update_id INTEGER NOT NULL UNIQUE
);

CREATE INDEX IF NOT EXISTS idx_telegram_upload_approvals_approved_at
ON telegram_upload_approvals(approved_at);

-- Approval records are append-only so a completed Telegram approval cannot be
-- silently edited or removed by application SQL.
CREATE TRIGGER IF NOT EXISTS telegram_upload_approvals_no_update
BEFORE UPDATE ON telegram_upload_approvals
BEGIN
  SELECT RAISE(ABORT, 'telegram_upload_approvals_are_immutable');
END;

CREATE TRIGGER IF NOT EXISTS telegram_upload_approvals_no_delete
BEFORE DELETE ON telegram_upload_approvals
BEGIN
  SELECT RAISE(ABORT, 'telegram_upload_approvals_are_immutable');
END;
