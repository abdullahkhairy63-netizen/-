-- The public viewer catalog contains structural Conan roots only; no sample episodes or fake media.
ALTER TABLE public.catalog_items DROP CONSTRAINT IF EXISTS catalog_items_content_type_check;
ALTER TABLE public.catalog_items ADD CONSTRAINT catalog_items_content_type_check
  CHECK (content_type IN ('series','movie','special','ova','ona','manga','news','post','event'));

ALTER TABLE content_workflow.requests DROP CONSTRAINT IF EXISTS requests_kind_check;
ALTER TABLE content_workflow.requests ADD CONSTRAINT requests_kind_check
  CHECK (kind IN ('episode','chapter','news','video','movie','special','ova','event'));

INSERT INTO public.catalog_items (
  id, content_type, slug, title, synopsis, status, created_at, updated_at
) VALUES
  ('conan-episodes','series','conan-episodes','المحقق كونان','فهرس حلقات المحقق كونان','published',now()::text,now()::text),
  ('conan-manga','manga','conan-manga','مانجا المحقق كونان','فهرس فصول مانجا المحقق كونان','published',now()::text,now()::text)
ON CONFLICT (slug) DO NOTHING;

ALTER TABLE public.catalog_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.catalog_entries ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.catalog_media ENABLE ROW LEVEL SECURITY;
GRANT SELECT ON public.catalog_items, public.catalog_entries, public.catalog_media TO anon, authenticated;

DROP POLICY IF EXISTS catalog_items_public_read ON public.catalog_items;
CREATE POLICY catalog_items_public_read ON public.catalog_items
  FOR SELECT TO anon, authenticated USING (status = 'published');
DROP POLICY IF EXISTS catalog_entries_public_read ON public.catalog_entries;
CREATE POLICY catalog_entries_public_read ON public.catalog_entries
  FOR SELECT TO anon, authenticated USING (status = 'published');
DROP POLICY IF EXISTS catalog_media_public_read ON public.catalog_media;
CREATE POLICY catalog_media_public_read ON public.catalog_media
  FOR SELECT TO anon, authenticated USING (status = 'approved');

REVOKE INSERT, UPDATE, DELETE ON public.catalog_items, public.catalog_entries, public.catalog_media
  FROM anon, authenticated;
