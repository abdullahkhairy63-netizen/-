ALTER TABLE media_assets ADD COLUMN file_name TEXT;
ALTER TABLE media_assets ADD COLUMN mime_type TEXT;
ALTER TABLE media_assets ADD COLUMN source_kind TEXT NOT NULL DEFAULT 'unknown'
CHECK (source_kind IN ('video', 'document', 'audio', 'animation', 'photo', 'unknown'));
