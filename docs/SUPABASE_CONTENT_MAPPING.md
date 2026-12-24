# Content record inventory

Source: cloudflare/worker/src/telegram_routes.js and current Supabase public schema.

## Existing records
- upload_requests: item and optional entry association, request message, expected qualities, pending/collecting status.
- media_assets: request association, quality, source message, file metadata, ingestion and replacement state.
- telegram_upload_approvals: approval record per request.
- telegram_updates: update processing status and retry tracking.
- audit_events: content workflow events.
- Supabase catalog_items, catalog_entries, catalog_media: published catalog and media references; all currently empty.
- Supabase character_profiles and quiz_questions: separate content collections; currently empty.

## Mapping gaps
- A content request record is needed to retain request-to-entry association and expected qualities.
- A submission record is needed to retain the Telegram message reference and per-quality metadata until publication.
- Approval and verification must remain separate from publication; preserve existing published media during replacement.
- News must enter through the designated bot submission and approval workflow, not manual admin authoring.
- Duplicate update handling and retries must not create duplicate submissions.
- Numbered slots are virtual in the viewer; preserve episode and chapter numbering.

## Validation
No live records were inserted or changed during this inventory. No runtime integration or deployment was performed. Verify the mapping against the complete current schema and workflow before implementation.
