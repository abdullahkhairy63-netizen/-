-- Media metadata only; video bytes stay in Telegram.
CREATE TABLE IF NOT EXISTS catalog_media (
 id text PRIMARY KEY,
 catalog_item_id text REFERENCES catalog_items(id) ON DELETE CASCADE,
 catalog_entry_id text REFERENCES catalog_entries(id) ON DELETE CASCADE,
 media_kind text NOT NULL CHECK (media_kind IN ('video','manga_page','image')),
 quality_label text,
 telegram_chat_id text NOT NULL,
 telegram_message_id bigint NOT NULL,
 page_number integer CHECK (page_number > 0),
 status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','approved','rejected','retired')),
 created_at timestamptz NOT NULL DEFAULT now(),
 CHECK ((catalog_item_id IS NOT NULL) <> (catalog_entry_id IS NOT NULL)),
 CHECK (media_kind <> 'manga_page' OR page_number IS NOT NULL)
);
CREATE INDEX IF NOT EXISTS idx_catalog_media_item ON catalog_media(catalog_item_id,status);
CREATE INDEX IF NOT EXISTS idx_catalog_media_entry ON catalog_media(catalog_entry_id,status);
ALTER TABLE catalog_media ENABLE ROW LEVEL SECURITY;
