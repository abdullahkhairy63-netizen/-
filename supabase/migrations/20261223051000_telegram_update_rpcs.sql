CREATE OR REPLACE FUNCTION public.begin_telegram_update(
  p_update_id bigint,
  p_update_type text
) RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
BEGIN
  INSERT INTO content_workflow.telegram_updates(update_id, update_type, processing_status)
  VALUES (p_update_id, left(p_update_type, 40), 'received')
  ON CONFLICT (update_id) DO NOTHING;
  RETURN FOUND;
END;
$$;

CREATE OR REPLACE FUNCTION public.finish_telegram_update(
  p_update_id bigint,
  p_status text,
  p_error_code text DEFAULT NULL
) RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
BEGIN
  IF p_status NOT IN ('processed','ignored','failed') THEN
    RAISE EXCEPTION 'invalid_update_status';
  END IF;
  UPDATE content_workflow.telegram_updates
  SET processing_status = p_status,
      processed_at = CASE WHEN p_status IN ('processed','ignored') THEN now() ELSE processed_at END,
      error_code = CASE WHEN p_status = 'failed' THEN left(p_error_code, 80) ELSE NULL END
  WHERE update_id = p_update_id;
END;
$$;

REVOKE ALL ON FUNCTION public.begin_telegram_update(bigint,text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.finish_telegram_update(bigint,text,text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.begin_telegram_update(bigint,text) TO service_role;
GRANT EXECUTE ON FUNCTION public.finish_telegram_update(bigint,text,text) TO service_role;