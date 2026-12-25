-- Remove older permissive read policies that bypassed the publication-state checks.
-- The replacement policies remain in place and require the parent catalog item/entry to be published.
DROP POLICY IF EXISTS catalog_items_public_read ON public.catalog_items;
DROP POLICY IF EXISTS catalog_entries_public_read ON public.catalog_entries;
DROP POLICY IF EXISTS catalog_media_public_read ON public.catalog_media;
