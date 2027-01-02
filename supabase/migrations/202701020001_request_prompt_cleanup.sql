-- Expose only the request prompt identifiers needed by the trusted content-workflow Edge Function.
-- The bot deletes its own prompt after a request is cancelled or successfully published.
CREATE OR REPLACE FUNCTION public.get_content_request_prompt(p_request_id text)
RETURNS TABLE (
  telegram_chat_id bigint,
  telegram_request_message_id bigint
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
  SELECT r.telegram_chat_id, r.telegram_request_message_id
  FROM content_workflow.requests AS r
  WHERE r.id = p_request_id
  LIMIT 1;
$$;

REVOKE ALL ON FUNCTION public.get_content_request_prompt(text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.get_content_request_prompt(text) TO service_role;
