-- News posts retain Telegram message references and render every attachment in order.
ALTER TABLE public.catalog_media
  ADD COLUMN IF NOT EXISTS media_metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS media_group_id text,
  ADD COLUMN IF NOT EXISTS media_order bigint NOT NULL DEFAULT 0;

ALTER TABLE public.catalog_media
  DROP CONSTRAINT IF EXISTS catalog_media_media_kind_check;
ALTER TABLE public.catalog_media
  ADD CONSTRAINT catalog_media_media_kind_check
  CHECK (media_kind IN ('video','manga_page','manga_pdf','image','animation','audio','voice','document','other'));

CREATE INDEX IF NOT EXISTS idx_catalog_media_news_post_order
  ON public.catalog_media(catalog_item_id, status, media_order)
  WHERE catalog_item_id IS NOT NULL;

-- Publish all attachments submitted for a news request when its item becomes public.
CREATE OR REPLACE FUNCTION public.attach_published_news_media()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
BEGIN
  IF NEW.content_type <> 'news' OR NEW.status <> 'published'
     OR OLD.status = 'published' THEN
    RETURN NEW;
  END IF;

  INSERT INTO public.catalog_media (
    id, catalog_item_id, catalog_entry_id, media_kind, quality_label,
    telegram_chat_id, telegram_message_id, page_number, status, created_at,
    media_metadata, media_group_id, media_order
  )
  SELECT
    gen_random_uuid()::text, NEW.id, NULL,
    CASE
      WHEN s.media_kind = 'photo' OR lower(coalesce(s.media_metadata->>'mime_type','')) LIKE 'image/%' THEN 'image'
      WHEN s.media_kind = 'video' THEN 'video'
      WHEN s.media_kind = 'animation' THEN 'animation'
      WHEN s.media_kind = 'audio' THEN 'audio'
      WHEN s.media_kind = 'voice' THEN 'voice'
      WHEN s.media_kind = 'document' THEN 'document'
      WHEN s.media_kind = 'other' THEN 'other'
      ELSE NULL
    END,
    NULL, s.telegram_chat_id, s.telegram_message_id, NULL, 'approved', now(),
    coalesce(s.media_metadata, '{}'::jsonb) || jsonb_build_object(
      'caption', coalesce(s.content, ''),
      'message_title', coalesce(s.title, '')
    ),
    nullif(s.media_metadata->>'media_group_id',''),
    s.telegram_message_id
  FROM content_workflow.requests r
  JOIN content_workflow.submissions s ON s.request_id = r.id
  WHERE r.catalog_item_id = NEW.id
    AND r.kind = 'news'
    AND s.status = 'verified'
    AND s.media_kind <> 'text'
    AND (
      s.media_kind IN ('photo','video','animation','audio','voice','document','other')
      OR lower(coalesce(s.media_metadata->>'mime_type','')) LIKE 'image/%'
    )
  ORDER BY s.telegram_message_id
  ON CONFLICT DO NOTHING;

  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_attach_published_news_media ON public.catalog_items;
CREATE TRIGGER trg_attach_published_news_media
AFTER UPDATE OF status ON public.catalog_items
FOR EACH ROW EXECUTE FUNCTION public.attach_published_news_media();
