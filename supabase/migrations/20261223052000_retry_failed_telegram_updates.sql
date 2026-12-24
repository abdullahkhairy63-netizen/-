CREATE OR REPLACE FUNCTION public.begin_telegram_update(
  p_update_id bigint,
  p_update_type text
) RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE
  v_id bigint;
BEGIN
  INSERT INTO content_workflow.telegram_updates(update_id, update_type, processing_status)
  VALUES (p_update_id, left(p_update_type, 40), 'received')
  ON CONFLICT (update_id) DO UPDATE
    SET processing_status = 'received', processed_at = NULL, error_code = NULL
    WHERE content_workflow.telegram_updates.processing_status = 'failed'
  RETURNING update_id INTO v_id;
  RETURN v_id IS NOT NULL;
END;
$$;

REVOKE ALL ON FUNCTION public.begin_telegram_update(bigint,text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.begin_telegram_update(bigint,text) TO service_role;