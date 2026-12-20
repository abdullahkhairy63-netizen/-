PRAGMA foreign_keys = ON;

-- Core catalog. Viewers are guests; no viewer account is required.
CREATE TABLE IF NOT EXISTS catalog_items (
  id TEXT PRIMARY KEY,
  content_type TEXT NOT NULL CHECK (content_type IN ('series', 'movie', 'special', 'ova', 'ona', 'manga', 'news', 'post')),
  slug TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL,
  synopsis TEXT,
  poster_url TEXT,
  banner_url TEXT,
  release_year INTEGER,
  status TEXT NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'published', 'archived')),
  published_at TEXT,
  created_by TEXT REFERENCES staff(id) ON DELETE SET NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_catalog_items_public
ON catalog_items(status, content_type, published_at DESC, id);

CREATE INDEX IF NOT EXISTS idx_catalog_items_title
ON catalog_items(title COLLATE NOCASE);

-- A series, manga or other parent can contain seasons, episodes or chapters.
-- Movies and standalone specials may keep their media directly on catalog_items.
CREATE TABLE IF NOT EXISTS catalog_entries (
  id TEXT PRIMARY KEY,
  catalog_item_id TEXT NOT NULL REFERENCES catalog_items(id) ON DELETE CASCADE,
  entry_type TEXT NOT NULL CHECK (entry_type IN ('season', 'episode', 'chapter', 'part')),
  season_number INTEGER,
  entry_number INTEGER,
  title TEXT NOT NULL,
  synopsis TEXT,
  sort_order INTEGER NOT NULL DEFAULT 0,
  status TEXT NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'published', 'archived')),
  published_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  CHECK (season_number IS NULL OR season_number >= 0),
  CHECK (entry_number IS NULL OR entry_number >= 0)
);

CREATE INDEX IF NOT EXISTS idx_catalog_entries_parent_order
ON catalog_entries(catalog_item_id, status, sort_order, id);

CREATE UNIQUE INDEX IF NOT EXISTS idx_catalog_entries_episode_number
ON catalog_entries(catalog_item_id, season_number, entry_number)
WHERE entry_type = 'episode' AND season_number IS NOT NULL AND entry_number IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idx_catalog_entries_chapter_number
ON catalog_entries(catalog_item_id, entry_number)
WHERE entry_type = 'chapter' AND entry_number IS NOT NULL;

-- A request is created before files are uploaded. It is invisible to viewers.
CREATE TABLE IF NOT EXISTS upload_requests (
  id TEXT PRIMARY KEY,
  catalog_item_id TEXT NOT NULL REFERENCES catalog_items(id) ON DELETE CASCADE,
  catalog_entry_id TEXT REFERENCES catalog_entries(id) ON DELETE CASCADE,
  requested_by TEXT NOT NULL REFERENCES staff(id) ON DELETE RESTRICT,
  expected_qualities_json TEXT NOT NULL DEFAULT '[]',
  status TEXT NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending', 'collecting', 'confirmed', 'cancelled', 'expired')),
  telegram_chat_id TEXT,
  telegram_request_message_id TEXT,
  notes TEXT,
  confirmed_by TEXT REFERENCES staff(id) ON DELETE SET NULL,
  confirmed_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_upload_requests_status_created
ON upload_requests(status, created_at);

CREATE INDEX IF NOT EXISTS idx_upload_requests_telegram_message
ON upload_requests(telegram_chat_id, telegram_request_message_id);

-- One row per playable quality variant. Keep Telegram message references so the
-- owner TDLib client can independently index the same private channel content.
CREATE TABLE IF NOT EXISTS media_assets (
  id TEXT PRIMARY KEY,
  catalog_item_id TEXT NOT NULL REFERENCES catalog_items(id) ON DELETE CASCADE,
  catalog_entry_id TEXT REFERENCES catalog_entries(id) ON DELETE CASCADE,
  upload_request_id TEXT REFERENCES upload_requests(id) ON DELETE SET NULL,
  quality_label TEXT NOT NULL,
  container TEXT,
  video_codec TEXT,
  audio_codec TEXT,
  duration_ms INTEGER,
  file_size_bytes INTEGER,
  telegram_chat_id TEXT NOT NULL,
  telegram_message_id TEXT NOT NULL,
  telegram_file_id TEXT,
  telegram_file_unique_id TEXT,
  status TEXT NOT NULL DEFAULT 'pending'
    CHECK (status IN ('pending', 'ready', 'replaced', 'unavailable')),
  uploaded_by_staff_id TEXT REFERENCES staff(id) ON DELETE SET NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_media_assets_item
ON media_assets(catalog_item_id, status, quality_label);

CREATE INDEX IF NOT EXISTS idx_media_assets_entry
ON media_assets(catalog_entry_id, status, quality_label);

CREATE UNIQUE INDEX IF NOT EXISTS idx_media_assets_item_quality
ON media_assets(catalog_item_id, quality_label)
WHERE catalog_entry_id IS NULL AND status = 'ready';

CREATE UNIQUE INDEX IF NOT EXISTS idx_media_assets_entry_quality
ON media_assets(catalog_entry_id, quality_label)
WHERE catalog_entry_id IS NOT NULL AND status = 'ready';

CREATE UNIQUE INDEX IF NOT EXISTS idx_media_assets_telegram_message
ON media_assets(telegram_chat_id, telegram_message_id);

-- Store update IDs for webhook replay protection; never persist full update bodies.
CREATE TABLE IF NOT EXISTS telegram_updates (
  update_id INTEGER PRIMARY KEY,
  update_type TEXT NOT NULL,
  processing_status TEXT NOT NULL DEFAULT 'received'
    CHECK (processing_status IN ('received', 'processed', 'ignored', 'failed')),
  received_at TEXT NOT NULL,
  processed_at TEXT,
  error_code TEXT
);

CREATE INDEX IF NOT EXISTS idx_telegram_updates_status_received
ON telegram_updates(processing_status, received_at);

-- Append-only application audit events. No update/delete API should be exposed.
CREATE TABLE IF NOT EXISTS audit_events (
  id TEXT PRIMARY KEY,
  actor_staff_id TEXT REFERENCES staff(id) ON DELETE SET NULL,
  action TEXT NOT NULL,
  entity_type TEXT NOT NULL,
  entity_id TEXT NOT NULL,
  metadata_json TEXT NOT NULL DEFAULT '{}',
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_audit_events_entity
ON audit_events(entity_type, entity_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_audit_events_actor
ON audit_events(actor_staff_id, created_at DESC);

-- Anonymous, per-install watch progress. Install IDs are random app-generated
-- identifiers; no name, email, phone number or Telegram identity is required.
CREATE TABLE IF NOT EXISTS viewer_progress (
  install_id TEXT NOT NULL,
  media_asset_id TEXT NOT NULL REFERENCES media_assets(id) ON DELETE CASCADE,
  position_ms INTEGER NOT NULL DEFAULT 0 CHECK (position_ms >= 0),
  duration_ms INTEGER NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
  completed INTEGER NOT NULL DEFAULT 0 CHECK (completed IN (0, 1)),
  updated_at TEXT NOT NULL,
  PRIMARY KEY (install_id, media_asset_id)
);

CREATE INDEX IF NOT EXISTS idx_viewer_progress_updated
ON viewer_progress(updated_at);
