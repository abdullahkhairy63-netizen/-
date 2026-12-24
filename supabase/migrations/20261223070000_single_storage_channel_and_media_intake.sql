-- One owner-managed private Telegram storage channel for every Conan content type.
-- The channel ID is registered by the authenticated owner after the TeleDrive/TDLib
-- client creates or connects the channel. It is never a manually maintained secret.
CREATE TABLE IF NOT EXISTS public.telegram_storage_config (
  singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton = true),
  chat_id text NOT NULL UNIQUE CHECK (chat_id ~ '^-?[0-9]+$'),
  channel_title text NOT NULL,
  connected_by uuid REFERENCES public.staff_accounts(id) ON DELETE SET NULL,
  connected_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.telegram_storage_config ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.telegram_storage_config FROM PUBLIC, anon, authenticated;
GRANT ALL ON public.telegram_storage_config TO service_role;

ALTER TABLE content_workflow.submissions
  ADD COLUMN IF NOT EXISTS media_kind text,
  ADD COLUMN IF NOT EXISTS media_metadata jsonb NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE content_workflow.submissions
  DROP CONSTRAINT IF EXISTS submissions_media_kind_check;
ALTER TABLE content_workflow.submissions
  ADD CONSTRAINT submissions_media_kind_check
  CHECK (media_kind IS NULL OR media_kind IN ('text','video','document','photo','audio','voice','animation','other'));

CREATE OR REPLACE FUNCTION public.ingest_telegram_content_submission(
  p_request_chat_id text,
  p_request_message_id bigint,
  p_submission_chat_id text,
  p_submission_message_id bigint,
  p_title text,
  p_content text,
  p_submitter_id text,
  p_submitter_username text,
  p_media_kind text,
  p_media_metadata jsonb
) RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, content_workflow
AS $$
DECLARE
  v_request content_workflow.requests%ROWTYPE;
  v_submission_id text;
BEGIN
  IF p_submission_chat_id IS DISTINCT FROM p_request_chat_id
     OR p_media_kind NOT IN ('text','video','document','photo','audio','voice','animation','other')
     OR (coalesce(trim(p_content), '') = '' AND p_media_kind = 'text') THEN
    RETURN jsonb_build_object('accepted', false, 'reason', 'invalid_submission');
  END IF;

  SELECT * INTO v_request
  FROM content_workflow.requests
  WHERE telegram_chat_id = p_request_chat_id
    AND telegram_request_message_id = p_request_message_id
    AND status IN ('pending','collecting')
  FOR UPDATE;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('accepted', false, 'reason', 'request_not_found');
  END IF;

  INSERT INTO content_workflow.submissions (
    id, request_id, telegram_chat_id, telegram_message_id,
    title, content, submitted_by_telegram_id, submitted_by_username,
    quality_label, file_size_bytes, media_kind, media_metadata, status
  ) VALUES (
    gen_random_uuid()::text, v_request.id, p_submission_chat_id, p_submission_message_id,
    left(coalesce(nullif(trim(p_title), ''), 'محتوى جديد'), 180),
    left(coalesce(p_content, ''), 12000),
    left(coalesce(p_submitter_id, ''), 80),
    left(coalesce(p_submitter_username, ''), 80),
    nullif(left(coalesce(p_media_metadata->>'quality_label', ''), 24), ''),
    CASE WHEN (p_media_metadata->>'file_size_bytes') ~ '^[0-9]+$'
      THEN (p_media_metadata->>'file_size_bytes')::bigint ELSE NULL END,
    p_media_kind,
    coalesce(p_media_metadata, '{}'::jsonb) - 'file_id',
    'pending'
  )
  ON CONFLICT (telegram_chat_id, telegram_message_id) DO NOTHING
  RETURNING id INTO v_submission_id;

  IF v_submission_id IS NOT NULL THEN
    UPDATE content_workflow.requests
    SET status = 'collecting', updated_at = now()
    WHERE id = v_request.id AND status = 'pending';
  END IF;

  RETURN jsonb_build_object(
    'accepted', v_submission_id IS NOT NULL OR EXISTS (
      SELECT 1 FROM content_workflow.submissions
      WHERE telegram_chat_id = p_submission_chat_id
        AND telegram_message_id = p_submission_message_id
    ),
    'duplicate', v_submission_id IS NULL,
    'request_id', v_request.id,
    'submission_id', v_submission_id
  );
END;
$$;

REVOKE ALL ON FUNCTION public.ingest_telegram_content_submission(text,bigint,text,bigint,text,text,text,text,text,jsonb)
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.ingest_telegram_content_submission(text,bigint,text,bigint,text,text,text,text,text,jsonb)
  TO service_role;

ALTER TABLE public.telegram_storage_config
  ADD COLUMN IF NOT EXISTS invite_link text,
  ADD COLUMN IF NOT EXISTS bot_verified_at timestamptz;
