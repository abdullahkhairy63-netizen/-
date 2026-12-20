-- Only server-generated Telegram invite links that require owner approval may be shared with viewers.
ALTER TABLE platform_owner
ADD COLUMN storage_invite_is_join_request INTEGER NOT NULL DEFAULT 0 CHECK (storage_invite_is_join_request IN (0, 1));
