-- Admin-managed routing for legacy Conan episodes. The default cutoff is data, not app code.
ALTER TABLE catalog_entries ADD COLUMN legacy_bot_link TEXT;

CREATE TABLE IF NOT EXISTS catalog_routing_settings (
  singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
  legacy_cutoff INTEGER NOT NULL DEFAULT 1122 CHECK (legacy_cutoff >= 0 AND legacy_cutoff <= 20000),
  updated_by TEXT REFERENCES staff(id),
  updated_at TEXT NOT NULL
);

INSERT OR IGNORE INTO catalog_routing_settings (singleton, legacy_cutoff, updated_at)
VALUES (1, 1122, CURRENT_TIMESTAMP);
