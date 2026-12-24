-- Supabase PostgreSQL: catalog foundation, not a complete backend.
-- Apply in a new project before importing catalog data.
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
  created_by TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_catalog_items_public
ON catalog_items(status, content_type, published_at DESC, id);

CREATE INDEX IF NOT EXISTS idx_catalog_items_title
ON catalog_items(lower(title));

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

