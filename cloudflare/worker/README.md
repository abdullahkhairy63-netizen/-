# TeleConnect API — Cloudflare Worker

This Worker is the planned backend for the TeleConnect Android app. It is being rebuilt on the feature branch; repository changes do not deploy the Worker or alter the user's live Cloudflare resources.

## Architecture
- Cloudflare Workers + D1 are the planned free-first API/data layer.
- Public viewers browse the catalog without an account.
- Staff actions require authenticated sessions and server-side role checks.
- Telegram Bot API is planned for channel upload-request notifications and message ingestion. The bot token must exist only as a Cloudflare Worker secret.
- The owner's TDLib session remains local to the Android app and is never sent to this Worker.
- Telegram Bot API file IDs and TDLib file IDs are not assumed to be interchangeable. The upload → channel update → TDLib indexing → playback path must be proven before production.

## Current D1 migrations
- `0001_initial.sql`: historical staff/session tables.
- `0002_shared_staff_password.sql`: historical shared-password compatibility column. This mechanism is not the final staff credential design.
- `0003_teleconnect_catalog_media.sql`: catalog, entries, upload requests, Telegram update de-duplication, media variants, audit events and anonymous watch progress.

Migrations are forward-only. Never rewrite migrations that may already have been applied remotely.

## Current API surface

### Public
- `GET /health`
- `GET /v1/catalog?type=series&cursor=...` — published catalog, 20 rows per page.
- `GET /v1/catalog/:slug` — published item, entries and ready media variants.

### Authenticated staff
- Existing legacy auth routes: `POST /v1/auth/login`, `GET /v1/auth/me`, staff request and owner staff-management routes.
- `POST /v1/admin/catalog/items` — create a draft catalog item.
- `POST /v1/admin/catalog/items/:id/entries` — create a season, episode, chapter or part.
- `POST /v1/admin/upload-requests` — create a pending media collection request.
- `GET /v1/admin/upload-requests` — list pending/collecting requests.
- `POST /v1/admin/upload-requests/:id/confirm` — publish only after pending media rows exist.
- `POST /v1/admin/upload-requests/:id/cancel` — cancel a pending request.

The bot webhook and channel-to-media ingestion routes are not implemented yet. Confirmation currently fails safely when no media file has been registered for the request.

## Security and operational notes
- Never commit credentials, Telegram bot tokens, Telegram API hashes, owner session files or Cloudflare secrets.
- The current historical staff request flow still has a shared-password implementation. Replace it with individual staff credentials/invitations before production use.
- New routes enforce role checks, bounded request bodies, prepared D1 statements and page-size limits.
- Audit events are append-only by application design; do not expose update/delete endpoints.
- No remote D1 migration, Worker deploy or Firebase production change has been performed by this rebuild.

## CI validation
GitHub Actions checks Worker JavaScript syntax and applies all D1 migrations to an ephemeral SQLite database. This does not validate remote Cloudflare configuration or deploy anything.
