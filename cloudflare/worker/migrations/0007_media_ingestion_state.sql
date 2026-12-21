-- Telegram approval only queues an asset for owner-side ingestion.
-- "ready" remains reserved for assets that have a real public delivery path.
ALTER TABLE media_assets ADD COLUMN ingestion_status TEXT NOT NULL DEFAULT 'queued'
  CHECK (ingestion_status IN ('queued', 'imported', 'failed'));
ALTER TABLE media_assets ADD COLUMN ingested_at TEXT;
ALTER TABLE media_assets ADD COLUMN ingested_file_size_bytes INTEGER;
ALTER TABLE media_assets ADD COLUMN ingested_sha256 TEXT;

CREATE INDEX IF NOT EXISTS idx_media_assets_ingestion_queue
ON media_assets(ingestion_status, status, created_at);
