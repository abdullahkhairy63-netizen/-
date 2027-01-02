-- Add a first-class designs category to the public Conan catalog.
ALTER TABLE public.catalog_items DROP CONSTRAINT IF EXISTS catalog_items_content_type_check;
ALTER TABLE public.catalog_items ADD CONSTRAINT catalog_items_content_type_check
  CHECK (content_type IN ('series','movie','special','ova','ona','manga','news','post','event','design'));
