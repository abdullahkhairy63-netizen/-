-- The public viewer catalog contains structural Conan roots only; no sample episodes or fake media.
ALTER TABLE public.catalog_items DROP CONSTRAINT IF EXISTS catalog_items_content_type_check;
ALTER TABLE public.catalog_items ADD CONSTRAINT catalog_items_content_type_check
  CHECK (content_type IN ('series','movie','special','ova','ona','manga','news','post','event'));

ALTER TABLE content_workflow.requests DROP CONSTRAINT IF EXISTS requests_status_check;
ALTER TABLE content_workflow.requests ADD CONSTRAINT requests_status_check
  CHECK (status IN ('pending','collecting','ready_for_review','approved','rejected','verified','published'));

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

CREATE OR REPLACE FUNCTION public.create_content_request(
  p_request_id text,
  p_kind text,
  p_entry_number integer,
  p_title text,
  p_chat_id text,
  p_request_message_id bigint,
  p_actor_id uuid
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE
  v_item_id text;
  v_entry_id text;
  v_entry_type text;
  v_slug text;
  v_content_type text;
  v_title text;
  v_number integer;
  v_request_id text := p_request_id;
BEGIN
  IF EXISTS (SELECT 1 FROM content_workflow.requests WHERE status IN ('pending','collecting')) THEN
    RAISE EXCEPTION 'active_request_exists';
  END IF;
  IF p_kind NOT IN ('episode','chapter','news','movie','special','ova','event') THEN
    RAISE EXCEPTION 'invalid_content_kind';
  END IF;
  IF p_kind IN ('episode','chapter') THEN
    IF p_kind = 'episode' AND p_entry_number IS NULL THEN
      SELECT greatest(1226, coalesce(max(entry_number) + 1, 1226)) INTO v_number
      FROM public.catalog_entries
      WHERE catalog_item_id = (SELECT id FROM public.catalog_items WHERE slug='conan-episodes')
        AND entry_type='episode' AND status='published';
    ELSE
      v_number := p_entry_number;
    END IF;
    IF v_number IS NULL OR v_number < 1 OR
       (p_kind = 'episode' AND v_number > 10000) OR
       (p_kind = 'chapter' AND v_number > 1000) THEN
      RAISE EXCEPTION 'invalid_entry_number';
    END IF;
    v_slug := CASE WHEN p_kind = 'episode' THEN 'conan-episodes' ELSE 'conan-manga' END;
    SELECT id INTO v_item_id FROM public.catalog_items WHERE slug = v_slug AND status = 'published';
    IF v_item_id IS NULL THEN RAISE EXCEPTION 'catalog_root_missing'; END IF;
    v_entry_type := CASE WHEN p_kind = 'episode' THEN 'episode' ELSE 'chapter' END;
    SELECT id INTO v_entry_id FROM public.catalog_entries
      WHERE catalog_item_id = v_item_id AND entry_type = v_entry_type
        AND entry_number = v_number
        AND (p_kind <> 'episode' OR season_number = 1)
      LIMIT 1;
    IF v_entry_id IS NULL THEN
      v_entry_id := gen_random_uuid()::text;
      INSERT INTO public.catalog_entries(
        id,catalog_item_id,entry_type,season_number,entry_number,title,sort_order,status,created_at,updated_at
      ) VALUES (
        v_entry_id,v_item_id,v_entry_type,CASE WHEN p_kind='episode' THEN 1 ELSE NULL END,
        v_number,CASE WHEN p_kind='episode' THEN 'الحلقة ' ELSE 'الفصل ' END || v_number,
        v_number,'draft',now()::text,now()::text
      );
    END IF;
    v_title := CASE WHEN p_kind='episode' THEN 'الحلقة ' ELSE 'الفصل ' END || v_number;
  ELSE
    v_content_type := p_kind;
    v_title := coalesce(nullif(trim(p_title),''), CASE p_kind
      WHEN 'news' THEN 'خبر جديد' WHEN 'movie' THEN 'فيلم جديد'
      WHEN 'special' THEN 'حلقة خاصة جديدة' WHEN 'ova' THEN 'OVA جديدة'
      ELSE 'حدث جديد' END);
    v_item_id := gen_random_uuid()::text;
    v_slug := p_kind || '-' || replace(gen_random_uuid()::text,'-','');
    INSERT INTO public.catalog_items(
      id,content_type,slug,title,synopsis,status,created_by,created_at,updated_at
    ) VALUES (v_item_id,v_content_type,v_slug,left(v_title,180),'','draft',p_actor_id::text,now()::text,now()::text);
  END IF;

  INSERT INTO content_workflow.requests(
    id,catalog_item_id,catalog_entry_id,kind,expected_qualities,telegram_chat_id,
    telegram_request_message_id,status
  ) VALUES (
    v_request_id,v_item_id,v_entry_id,p_kind,'{}',p_chat_id,p_request_message_id,'pending'
  );
  RETURN jsonb_build_object('id',v_request_id,'catalog_item_id',v_item_id,
    'catalog_entry_id',v_entry_id,'slot',v_title);
END;
$$;

CREATE OR REPLACE FUNCTION public.list_content_requests(p_limit integer DEFAULT 50)
RETURNS jsonb
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
  SELECT coalesce(jsonb_agg(to_jsonb(q) ORDER BY q.created_at DESC),'[]'::jsonb)
  FROM (
    SELECT r.id,r.kind,r.status,r.created_at,i.title AS item_title,
      CASE WHEN e.id IS NULL THEN NULL ELSE jsonb_build_object(
        'id',e.id,'title',e.title,'entry_number',e.entry_number
      ) END AS entry,
      coalesce((
        SELECT jsonb_agg(jsonb_build_object(
          'id',s.id,'title',s.title,'content',s.content,'quality_label',s.quality_label,
          'file_size_bytes',s.file_size_bytes,'media_kind',s.media_kind,
          'media_metadata',s.media_metadata,'status',s.status,'telegram_message_id',s.telegram_message_id
        ) ORDER BY s.created_at)
        FROM content_workflow.submissions s WHERE s.request_id = r.id
      ),'[]'::jsonb) AS submissions
    FROM content_workflow.requests r
    JOIN public.catalog_items i ON i.id = r.catalog_item_id
    LEFT JOIN public.catalog_entries e ON e.id = r.catalog_entry_id
    ORDER BY r.created_at DESC
    LIMIT greatest(1,least(coalesce(p_limit,50),100))
  ) q;
$$;

CREATE OR REPLACE FUNCTION public.decide_content_request(
  p_request_id text, p_approve boolean, p_actor_id uuid
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE v_request content_workflow.requests%ROWTYPE; v_count integer;
BEGIN
  SELECT * INTO v_request FROM content_workflow.requests WHERE id=p_request_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'request_not_found'; END IF;
  IF v_request.status <> 'ready_for_review' THEN RAISE EXCEPTION 'invalid_request_state'; END IF;
  SELECT count(*) INTO v_count FROM content_workflow.submissions
    WHERE request_id=p_request_id AND status='pending';
  IF p_approve AND v_count=0 THEN RAISE EXCEPTION 'no_submissions'; END IF;
  UPDATE content_workflow.submissions SET status=CASE WHEN p_approve THEN 'approved' ELSE 'rejected' END,
    updated_at=now() WHERE request_id=p_request_id AND status='pending';
  UPDATE content_workflow.requests SET status=CASE WHEN p_approve THEN 'approved' ELSE 'rejected' END,
    updated_at=now() WHERE id=p_request_id;
  INSERT INTO content_workflow.audit_events(id,action,entity_type,entity_id,metadata)
    VALUES(gen_random_uuid()::text,CASE WHEN p_approve THEN 'content.approved' ELSE 'content.rejected' END,
      'content_request',p_request_id,jsonb_build_object('actor_id',p_actor_id));
  RETURN jsonb_build_object('ok',true,'status',CASE WHEN p_approve THEN 'approved' ELSE 'rejected' END);
END;
$$;

CREATE OR REPLACE FUNCTION public.verify_content_request(p_request_id text,p_actor_id uuid)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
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
    OR (v_request.kind='chapter' AND (media_kind='photo' OR lower(coalesce(media_metadata->>'mime_type','')) LIKE 'image/%'))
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
$$;

CREATE UNIQUE INDEX IF NOT EXISTS catalog_media_entry_quality_unique
  ON public.catalog_media(catalog_entry_id,quality_label)
  WHERE catalog_entry_id IS NOT NULL AND media_kind='video' AND status='approved' AND quality_label IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS catalog_media_item_quality_unique
  ON public.catalog_media(catalog_item_id,quality_label)
  WHERE catalog_item_id IS NOT NULL AND media_kind='video' AND status='approved' AND quality_label IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS catalog_media_manga_page_unique
  ON public.catalog_media(catalog_entry_id,page_number)
  WHERE catalog_entry_id IS NOT NULL AND media_kind='manga_page' AND status='approved';

CREATE OR REPLACE FUNCTION public.publish_content_request(p_request_id text,p_actor_id uuid)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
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
$$;

REVOKE ALL ON FUNCTION public.create_content_request(text,text,integer,text,text,bigint,uuid) FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.list_content_requests(integer) FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.decide_content_request(text,boolean,uuid) FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.verify_content_request(text,uuid) FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.publish_content_request(text,uuid) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.create_content_request(text,text,integer,text,text,bigint,uuid) TO service_role;
GRANT EXECUTE ON FUNCTION public.list_content_requests(integer) TO service_role;
GRANT EXECUTE ON FUNCTION public.decide_content_request(text,boolean,uuid) TO service_role;
GRANT EXECUTE ON FUNCTION public.verify_content_request(text,uuid) TO service_role;
GRANT EXECUTE ON FUNCTION public.publish_content_request(text,uuid) TO service_role;

-- Staff uploads are correlated to the single active request; no reply-to-request message is required.
CREATE UNIQUE INDEX IF NOT EXISTS content_workflow_one_active_upload_request
  ON content_workflow.requests ((true)) WHERE status IN ('pending','collecting');

CREATE OR REPLACE FUNCTION public.ingest_telegram_submission_for_active_request(
  p_submission_chat_id text,
  p_submission_message_id bigint,
  p_title text,
  p_content text,
  p_submitter_id text,
  p_submitter_username text,
  p_media_kind text,
  p_media_metadata jsonb
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE v_request content_workflow.requests%ROWTYPE; v_submission_id text;
BEGIN
  SELECT * INTO v_request FROM content_workflow.requests
    WHERE telegram_chat_id=p_submission_chat_id AND status IN ('pending','collecting')
    ORDER BY created_at DESC LIMIT 1 FOR UPDATE;
  IF NOT FOUND THEN RETURN jsonb_build_object('accepted',false,'reason','no_active_request'); END IF;
  IF p_media_kind NOT IN ('text','video','document','photo','audio','voice','animation','other')
     OR (coalesce(trim(p_content),'')='' AND p_media_kind='text') THEN
    RETURN jsonb_build_object('accepted',false,'reason','invalid_submission');
  END IF;
  INSERT INTO content_workflow.submissions(
    id,request_id,telegram_chat_id,telegram_message_id,title,content,
    submitted_by_telegram_id,submitted_by_username,quality_label,file_size_bytes,
    media_kind,media_metadata,status
  ) VALUES (
    gen_random_uuid()::text,v_request.id,p_submission_chat_id,p_submission_message_id,
    left(coalesce(nullif(trim(p_title),''),'محتوى جديد'),180),left(coalesce(p_content,''),12000),
    left(coalesce(p_submitter_id,''),80),left(coalesce(p_submitter_username,''),80),
    nullif(left(coalesce(p_media_metadata->>'quality_label',''),24),''),
    CASE WHEN (p_media_metadata->>'file_size_bytes') ~ '^[0-9]+$'
      THEN (p_media_metadata->>'file_size_bytes')::bigint ELSE NULL END,
    p_media_kind,coalesce(p_media_metadata,'{}'::jsonb)-'file_id','pending'
  ) ON CONFLICT (telegram_chat_id,telegram_message_id) DO NOTHING
  RETURNING id INTO v_submission_id;
  IF v_submission_id IS NOT NULL THEN
    UPDATE content_workflow.requests SET status='collecting',updated_at=now()
      WHERE id=v_request.id AND status='pending';
  END IF;
  RETURN jsonb_build_object('accepted',v_submission_id IS NOT NULL OR EXISTS(
    SELECT 1 FROM content_workflow.submissions WHERE telegram_chat_id=p_submission_chat_id
      AND telegram_message_id=p_submission_message_id),
    'duplicate',v_submission_id IS NULL,'request_id',v_request.id,'submission_id',v_submission_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.complete_telegram_upload_request(p_chat_id text,p_request_id text)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE v_request content_workflow.requests%ROWTYPE; v_count integer; v_qualities jsonb;
BEGIN
  SELECT * INTO v_request FROM content_workflow.requests
    WHERE telegram_chat_id=p_chat_id AND id=p_request_id AND status IN ('pending','collecting')
    FOR UPDATE;
  IF NOT FOUND THEN RETURN jsonb_build_object('accepted',false,'reason','no_active_request'); END IF;
  SELECT count(*),coalesce(jsonb_agg(q.quality_label ORDER BY q.quality_label),'[]'::jsonb)
    INTO v_count,v_qualities
  FROM (SELECT DISTINCT quality_label FROM content_workflow.submissions
    WHERE request_id=v_request.id AND status='pending' AND quality_label IS NOT NULL) q;
  SELECT count(*) INTO v_count FROM content_workflow.submissions
    WHERE request_id=v_request.id AND status='pending';
  IF v_count=0 THEN RETURN jsonb_build_object('accepted',false,'reason','no_submissions'); END IF;
  UPDATE content_workflow.requests SET status='ready_for_review',updated_at=now() WHERE id=v_request.id;
  RETURN jsonb_build_object('accepted',true,'request_id',v_request.id,'kind',v_request.kind,
    'request_message_id',v_request.telegram_request_message_id,
    'submission_count',v_count,'qualities',v_qualities);
END;
$$;

REVOKE ALL ON FUNCTION public.ingest_telegram_submission_for_active_request(text,bigint,text,text,text,text,text,jsonb)
  FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.complete_telegram_upload_request(text,text) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.ingest_telegram_submission_for_active_request(text,bigint,text,text,text,text,text,jsonb)
  TO service_role;
GRANT EXECUTE ON FUNCTION public.complete_telegram_upload_request(text,text) TO service_role;

CREATE OR REPLACE FUNCTION public.next_conan_episode_number()
RETURNS integer
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
  SELECT greatest(1226, coalesce(max(e.entry_number) + 1, 1226))
  FROM public.catalog_entries e
  JOIN public.catalog_items i ON i.id=e.catalog_item_id
  WHERE i.slug='conan-episodes' AND e.entry_type='episode' AND e.status='published';
$$;
REVOKE ALL ON FUNCTION public.next_conan_episode_number() FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.next_conan_episode_number() TO service_role;

CREATE OR REPLACE FUNCTION public.cancel_content_request(p_request_id text,p_actor_id uuid)
RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE v_request content_workflow.requests%ROWTYPE;
BEGIN
  SELECT * INTO v_request FROM content_workflow.requests WHERE id=p_request_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'request_not_found'; END IF;
  IF v_request.status NOT IN ('pending','collecting') THEN RAISE EXCEPTION 'invalid_request_state'; END IF;
  UPDATE content_workflow.submissions SET status='retired',updated_at=now()
    WHERE request_id=p_request_id AND status='pending';
  UPDATE content_workflow.requests SET status='rejected',updated_at=now() WHERE id=p_request_id;
  INSERT INTO content_workflow.audit_events(id,action,entity_type,entity_id,metadata)
    VALUES(gen_random_uuid()::text,'content.cancelled','content_request',p_request_id,
      jsonb_build_object('actor_id',p_actor_id));
  RETURN jsonb_build_object('ok',true,'status','rejected');
END;
$$;
REVOKE ALL ON FUNCTION public.cancel_content_request(text,uuid) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.cancel_content_request(text,uuid) TO service_role;

CREATE OR REPLACE FUNCTION public.set_content_request_prompt(
  p_request_id text,p_chat_id text,p_message_id bigint
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
BEGIN
  UPDATE content_workflow.requests SET telegram_request_message_id=p_message_id,updated_at=now()
    WHERE id=p_request_id AND telegram_chat_id=p_chat_id
      AND status IN ('pending','collecting');
  IF NOT FOUND THEN RAISE EXCEPTION 'request_not_found'; END IF;
  RETURN jsonb_build_object('ok',true);
END;
$$;
REVOKE ALL ON FUNCTION public.set_content_request_prompt(text,text,bigint) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.set_content_request_prompt(text,text,bigint) TO service_role;
