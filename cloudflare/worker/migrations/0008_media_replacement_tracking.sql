-- Keep the currently published variant active until its replacement has
-- passed ingestion and a separate public-delivery readiness check.
ALTER TABLE media_assets ADD COLUMN replaces_media_asset_id TEXT
  REFERENCES media_assets(id) ON DELETE SET NULL;
