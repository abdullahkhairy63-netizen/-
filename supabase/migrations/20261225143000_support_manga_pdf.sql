
-- Support one Telegram-hosted PDF per Conan manga chapter, while retaining image pages.
ALTER TABLE public.catalog_media DROP CONSTRAINT IF EXISTS catalog_media_media_kind_check;
ALTER TABLE public.catalog_media ADD CONSTRAINT catalog_media_media_kind_check
  CHECK (media_kind = ANY (ARRAY['video'::text, 'manga_page'::text, 'image'::text, 'manga_pdf'::text]));
CREATE UNIQUE INDEX IF NOT EXISTS catalog_media_manga_pdf_unique
  ON public.catalog_media(catalog_entry_id)
  WHERE catalog_entry_id IS NOT NULL AND media_kind='manga_pdf' AND status='approved';

CREATE OR REPLACE FUNCTION public.verify_content_request(p_request_id text, p_actor_id uuid)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'pg_catalog', 'public', 'content_workflow'
AS $function$
DECLARE v_request content_workflow.requests%ROWTYPE; v_count integer; v_usable integer;
BEGIN
  SELECT * INTO v_request FROM content_workflow.requests WHERE id=p_request_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'request_not_found'; END IF;
  IF v_request.status <> 'approved' THEN RAISE EXCEPTION 'invalid_request_state'; END IF;
  SELECT count(*),count(*) FILTER (WHERE
    (v_request.kind IN ('episode','movie','special','ova','event','video') AND
      (media_kind='video' OR (media_kind='document' AND (
        lower(coalesce(media_metadata->>'mime_type','')) LIKE 'video/%' OR
        lower(coalesce(media_metadata->>'file_name','')) ~ '\.(mp4|mkv|mov|webm|m4v)$'
      ))))
    OR (v_request.kind='chapter' AND (
      media_kind='photo'
      OR lower(coalesce(media_metadata->>'mime_type','')) LIKE 'image/%'
      OR (media_kind='document' AND (
        lower(coalesce(media_metadata->>'mime_type',''))='application/pdf'
        OR lower(coalesce(media_metadata->>'file_name','')) LIKE '%.pdf'
      ))
    ))
  ) INTO v_count,v_usable
  FROM content_workflow.submissions WHERE request_id=p_request_id AND status='approved';
  IF v_count=0 THEN RAISE EXCEPTION 'no_approved_submissions'; END IF;
  IF v_request.kind='news' THEN
    IF NOT EXISTS(SELECT 1 FROM content_workflow.submissions WHERE request_id=p_request_id
      AND status='approved' AND length(trim(coalesce(content,'')))>0) THEN
      RAISE EXCEPTION 'news_text_required';
    END IF;
  ELSIF v_usable=0 THEN RAISE EXCEPTION 'no_usable_media';
  END IF;
  UPDATE content_workflow.submissions SET status='verified',updated_at=now()
    WHERE request_id=p_request_id AND status='approved';
  UPDATE content_workflow.requests SET status='verified',updated_at=now() WHERE id=p_request_id;
  INSERT INTO content_workflow.audit_events(id,action,entity_type,entity_id,metadata)
    VALUES(gen_random_uuid()::text,'content.verified','content_request',p_request_id,
      jsonb_build_object('actor_id',p_actor_id));
  RETURN jsonb_build_object('ok',true,'status','verified');
END;
$function$;

CREATE OR REPLACE FUNCTION public.publish_content_request(p_request_id text, p_actor_id uuid)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'pg_catalog', 'public', 'content_workflow'
AS $function$
DECLARE
  v_request content_workflow.requests%ROWTYPE;
  v_submission content_workflow.submissions%ROWTYPE;
  v_media_kind text;
  v_page integer := 0;
  v_published integer := 0;
  v_now text := now()::text;
  v_mime text;
  v_name text;
BEGIN
  SELECT * INTO v_request FROM content_workflow.requests WHERE id=p_request_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'request_not_found'; END IF;
  IF v_request.status <> 'verified' THEN RAISE EXCEPTION 'invalid_request_state'; END IF;

  IF v_request.kind='news' THEN
    SELECT * INTO v_submission FROM content_workflow.submissions
      WHERE request_id=p_request_id AND status='verified' AND length(trim(coalesce(content,'')))>0
      ORDER BY created_at LIMIT 1;
    IF NOT FOUND THEN RAISE EXCEPTION 'news_text_required'; END IF;
    UPDATE public.catalog_items SET title=left(coalesce(nullif(v_submission.title,''),'خبر جديد'),180),
      synopsis=left(coalesce(v_submission.content,''),12000),status='published',
      published_at=v_now,updated_at=v_now WHERE id=v_request.catalog_item_id;
  ELSE
    IF v_request.catalog_entry_id IS NOT NULL THEN
      SELECT * INTO v_submission FROM content_workflow.submissions
        WHERE request_id=p_request_id AND status='verified' AND length(trim(coalesce(content,'')))>0
        ORDER BY created_at LIMIT 1;
      IF FOUND THEN
        UPDATE public.catalog_entries SET synopsis=left(v_submission.content,12000),updated_at=v_now
          WHERE id=v_request.catalog_entry_id;
      END IF;
    ELSE
      SELECT * INTO v_submission FROM content_workflow.submissions
        WHERE request_id=p_request_id AND status='verified'
          AND (coalesce(title,'') <> 'محتوى جديد' OR length(trim(coalesce(content,'')))>0)
        ORDER BY created_at LIMIT 1;
      IF FOUND THEN
        UPDATE public.catalog_items SET
          title=CASE WHEN coalesce(v_submission.title,'') <> 'محتوى جديد'
            THEN left(v_submission.title,180) ELSE title END,
          synopsis=CASE WHEN length(trim(coalesce(v_submission.content,'')))>0
            THEN left(v_submission.content,12000) ELSE synopsis END,
          updated_at=v_now
        WHERE id=v_request.catalog_item_id;
      END IF;
    END IF;
    FOR v_submission IN SELECT * FROM content_workflow.submissions
      WHERE request_id=p_request_id AND status='verified' ORDER BY created_at
    LOOP
      v_mime := lower(coalesce(v_submission.media_metadata->>'mime_type',''));
      v_name := lower(coalesce(v_submission.media_metadata->>'file_name',''));
      v_media_kind := NULL;
      IF v_request.kind IN ('episode','movie','special','ova','event','video') THEN
        IF v_submission.media_kind='video' OR
          (v_submission.media_kind='document' AND (v_mime LIKE 'video/%' OR v_name ~ '\.(mp4|mkv|mov|webm|m4v)$')) THEN
          v_media_kind := 'video';
        END IF;
      ELSIF v_request.kind='chapter' AND
        (v_submission.media_kind='photo' OR v_mime LIKE 'image/%') THEN
        v_media_kind := 'manga_page';
        v_page := v_page + 1;
      ELSIF v_request.kind='chapter' AND v_submission.media_kind='document'
        AND (v_mime='application/pdf' OR v_name LIKE '%.pdf') THEN
        v_media_kind := 'manga_pdf';
      END IF;
      IF v_media_kind='video' AND v_submission.quality_label IS NOT NULL AND v_request.catalog_entry_id IS NOT NULL THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,status,created_at
        ) VALUES (gen_random_uuid()::text,NULL,v_request.catalog_entry_id,'video',
          v_submission.quality_label,v_submission.telegram_chat_id,v_submission.telegram_message_id,'approved',now())
        ON CONFLICT (catalog_entry_id,quality_label)
          WHERE catalog_entry_id IS NOT NULL AND media_kind='video' AND status='approved' AND quality_label IS NOT NULL
        DO UPDATE SET telegram_chat_id=EXCLUDED.telegram_chat_id,
          telegram_message_id=EXCLUDED.telegram_message_id,created_at=now();
        v_published := v_published + 1;
      ELSIF v_media_kind='video' AND v_submission.quality_label IS NOT NULL AND v_request.catalog_entry_id IS NULL THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,status,created_at
        ) VALUES (gen_random_uuid()::text,v_request.catalog_item_id,NULL,'video',
          v_submission.quality_label,v_submission.telegram_chat_id,v_submission.telegram_message_id,'approved',now())
        ON CONFLICT (catalog_item_id,quality_label)
          WHERE catalog_item_id IS NOT NULL AND media_kind='video' AND status='approved' AND quality_label IS NOT NULL
        DO UPDATE SET telegram_chat_id=EXCLUDED.telegram_chat_id,
          telegram_message_id=EXCLUDED.telegram_message_id,created_at=now();
        v_published := v_published + 1;
      ELSIF v_media_kind='video' AND v_request.catalog_entry_id IS NOT NULL THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,status,created_at
        ) VALUES (gen_random_uuid()::text,NULL,v_request.catalog_entry_id,'video',NULL,
          v_submission.telegram_chat_id,v_submission.telegram_message_id,'approved',now());
        v_published := v_published + 1;
      ELSIF v_media_kind='video' AND v_request.catalog_entry_id IS NULL THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,status,created_at
        ) VALUES (gen_random_uuid()::text,v_request.catalog_item_id,NULL,'video',NULL,
          v_submission.telegram_chat_id,v_submission.telegram_message_id,'approved',now());
        v_published := v_published + 1;
      ELSIF v_media_kind='manga_page' THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,page_number,status,created_at
        ) VALUES (gen_random_uuid()::text,NULL,v_request.catalog_entry_id,'manga_page',NULL,
          v_submission.telegram_chat_id,v_submission.telegram_message_id,v_page,'approved',now())
        ON CONFLICT (catalog_entry_id,page_number)
          WHERE catalog_entry_id IS NOT NULL AND media_kind='manga_page' AND status='approved'
        DO UPDATE SET telegram_chat_id=EXCLUDED.telegram_chat_id,
          telegram_message_id=EXCLUDED.telegram_message_id,created_at=now();
        v_published := v_published + 1;
      ELSIF v_media_kind='manga_pdf' THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,page_number,status,created_at
        ) VALUES (
          gen_random_uuid()::text,NULL,v_request.catalog_entry_id,'manga_pdf',NULL,
          v_submission.telegram_chat_id,v_submission.telegram_message_id,NULL,'approved',now()
        )
        ON CONFLICT (catalog_entry_id)
          WHERE catalog_entry_id IS NOT NULL AND media_kind='manga_pdf' AND status='approved'
        DO UPDATE SET telegram_chat_id=EXCLUDED.telegram_chat_id,
          telegram_message_id=EXCLUDED.telegram_message_id,created_at=now();
        v_published := v_published + 1;
      ELSIF v_media_kind IS NOT NULL THEN
        INSERT INTO public.catalog_media(
          id,catalog_item_id,catalog_entry_id,media_kind,quality_label,telegram_chat_id,
          telegram_message_id,page_number,status,created_at
        ) VALUES (
          gen_random_uuid()::text,v_request.catalog_item_id,NULL,v_media_kind,v_submission.quality_label,
          v_submission.telegram_chat_id,v_submission.telegram_message_id,NULL,'approved',now()
        );
        v_published := v_published + 1;
      END IF;
    END LOOP;
    IF v_published=0 THEN RAISE EXCEPTION 'no_publishable_media'; END IF;
    IF v_request.catalog_entry_id IS NOT NULL THEN
      UPDATE public.catalog_entries SET status='published',published_at=v_now,updated_at=v_now
        WHERE id=v_request.catalog_entry_id;
    ELSE
      UPDATE public.catalog_items SET status='published',published_at=v_now,updated_at=v_now
        WHERE id=v_request.catalog_item_id;
    END IF;
  END IF;

  UPDATE content_workflow.requests SET status='published',updated_at=now() WHERE id=p_request_id;
  INSERT INTO content_workflow.audit_events(id,action,entity_type,entity_id,metadata)
    VALUES(gen_random_uuid()::text,'content.published','content_request',p_request_id,
      jsonb_build_object('actor_id',p_actor_id,'media_count',v_published));
  RETURN jsonb_build_object('ok',true,'status','published','media_count',v_published);
END;
$function$;

REVOKE ALL ON FUNCTION public.verify_content_request(text,uuid) FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.publish_content_request(text,uuid) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.verify_content_request(text,uuid) TO service_role;
GRANT EXECUTE ON FUNCTION public.publish_content_request(text,uuid) TO service_role;
