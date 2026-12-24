-- Telegram webhook intake support. Private workflow tables remain RLS-protected;
-- only the Supabase service role can call the narrowly scoped RPC entry points.
ALTER TABLE content_workflow.submissions
  ADD COLUMN IF NOT EXISTS title text,
  ADD COLUMN IF NOT EXISTS content text,
  ADD COLUMN IF NOT EXISTS submitted_by_telegram_id text,
  ADD COLUMN IF NOT EXISTS submitted_by_username text,
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE content_workflow.approvals
  ADD COLUMN IF NOT EXISTS telegram_user_id text,
  ADD COLUMN IF NOT EXISTS telegram_username text,
  ADD COLUMN IF NOT EXISTS telegram_update_id bigint;

CREATE TABLE IF NOT EXISTS content_workflow.telegram_updates (
  update_id bigint PRIMARY KEY,
  update_type text NOT NULL,
  processing_status text NOT NULL DEFAULT 'received'
    CHECK (processing_status IN ('received','processed','ignored','failed')),
  received_at timestamptz NOT NULL DEFAULT now(),
  processed_at timestamptz,
  error_code text
);
ALTER TABLE content_workflow.telegram_updates ENABLE ROW LEVEL SECURITY;

CREATE TABLE IF NOT EXISTS content_workflow.audit_events (
  id text PRIMARY KEY,
  actor_telegram_id text,
  action text NOT NULL,
  entity_type text NOT NULL,
  entity_id text NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE content_workflow.audit_events ENABLE ROW LEVEL SECURITY;

CREATE INDEX IF NOT EXISTS content_workflow_requests_status_created_idx
  ON content_workflow.requests(status, created_at DESC);
CREATE INDEX IF NOT EXISTS content_workflow_submissions_request_created_idx
  ON content_workflow.submissions(request_id, created_at DESC);

CREATE OR REPLACE FUNCTION public.ingest_telegram_news_submission(
  p_request_chat_id text,
  p_request_message_id bigint,
  p_submission_chat_id text,
  p_submission_message_id bigint,
  p_title text,
  p_content text,
  p_submitter_id text,
  p_submitter_username text
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE
  v_request content_workflow.requests%ROWTYPE;
  v_submission_id text;
BEGIN
  SELECT * INTO v_request
  FROM content_workflow.requests
  WHERE telegram_chat_id = p_request_chat_id
    AND telegram_request_message_id = p_request_message_id
    AND kind = 'news'
    AND status IN ('pending','collecting')
  FOR UPDATE;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('accepted', false, 'reason', 'request_not_found');
  END IF;

  INSERT INTO content_workflow.submissions (
    id, request_id, telegram_chat_id, telegram_message_id,
    title, content, submitted_by_telegram_id, submitted_by_username, status
  ) VALUES (
    gen_random_uuid()::text, v_request.id, p_submission_chat_id, p_submission_message_id,
    left(p_title, 180), left(p_content, 12000), p_submitter_id, p_submitter_username, 'pending'
  )
  ON CONFLICT (telegram_chat_id, telegram_message_id) DO NOTHING
  RETURNING id INTO v_submission_id;

  UPDATE content_workflow.requests
  SET status = 'collecting', updated_at = now()
  WHERE id = v_request.id AND status = 'pending';

  RETURN jsonb_build_object(
    'accepted', true,
    'duplicate', v_submission_id IS NULL,
    'request_id', v_request.id,
    'submission_id', v_submission_id
  );
END;
$$;

CREATE OR REPLACE FUNCTION public.approve_telegram_news_request(
  p_request_id text,
  p_request_chat_id text,
  p_request_message_id bigint,
  p_approver_id text,
  p_approver_username text,
  p_update_id bigint
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE
  v_request content_workflow.requests%ROWTYPE;
BEGIN
  SELECT * INTO v_request
  FROM content_workflow.requests
  WHERE id = p_request_id
    AND telegram_chat_id = p_request_chat_id
    AND telegram_request_message_id = p_request_message_id
    AND kind = 'news'
  FOR UPDATE;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('approved', false, 'reason', 'request_not_found');
  END IF;

  IF v_request.status IN ('approved','verified','published') THEN
    RETURN jsonb_build_object('approved', true, 'already_approved', true);
  END IF;

  IF v_request.status <> 'collecting' OR NOT EXISTS (
    SELECT 1 FROM content_workflow.submissions
    WHERE request_id = p_request_id AND status = 'pending'
  ) THEN
    RETURN jsonb_build_object('approved', false, 'reason', 'submission_missing');
  END IF;

  INSERT INTO content_workflow.approvals (
    request_id, telegram_message_id, telegram_user_id, telegram_username, telegram_update_id
  ) VALUES (
    p_request_id, p_request_message_id, p_approver_id, p_approver_username, p_update_id
  ) ON CONFLICT (request_id) DO NOTHING;

  UPDATE content_workflow.submissions
  SET status = 'approved', updated_at = now()
  WHERE request_id = p_request_id AND status = 'pending';

  UPDATE content_workflow.requests
  SET status = 'approved', updated_at = now()
  WHERE id = p_request_id AND status = 'collecting';

  INSERT INTO content_workflow.audit_events (
    id, actor_telegram_id, action, entity_type, entity_id, metadata
  ) VALUES (
    gen_random_uuid()::text, p_approver_id, 'news.telegram_approved',
    'content_request', p_request_id,
    jsonb_build_object('telegram_username', p_approver_username, 'telegram_update_id', p_update_id)
  );

  RETURN jsonb_build_object('approved', true, 'already_approved', false);
END;
$$;

REVOKE ALL ON FUNCTION public.ingest_telegram_news_submission(text,bigint,text,bigint,text,text,text,text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.approve_telegram_news_request(text,text,bigint,text,text,bigint) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.ingest_telegram_news_submission(text,bigint,text,bigint,text,text,text,text) TO service_role;
GRANT EXECUTE ON FUNCTION public.approve_telegram_news_request(text,text,bigint,text,text,bigint) TO service_role;