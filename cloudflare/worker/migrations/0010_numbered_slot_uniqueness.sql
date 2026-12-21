-- Numbered slots use one global number per collection, independent of season.
-- Review existing duplicates before applying this migration to a populated database.
CREATE UNIQUE INDEX IF NOT EXISTS idx_catalog_numbered_slot_unique
ON catalog_entries(catalog_item_id, entry_type, entry_number)
WHERE entry_type IN ('episode', 'chapter') AND entry_number IS NOT NULL;
