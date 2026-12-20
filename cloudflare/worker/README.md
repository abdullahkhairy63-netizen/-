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
- `0003_teleconnect_catalog_media.sql`: catalog, entries, upload requests, Telegram update de-duplication, media variants, audit events and anonymous watch progress.\n- `0006_telegram_upload_approvals.sql`: immutable Telegram approval records.\n- `0007_media_ingestion_state.sql`: separates owner-side TDLib import state from public media readiness.\n- `0008_media_replacement_tracking.sql`: tracks replacement candidates without removing the currently active variant.

Migrations are forward-only. Never rewrite migrations that may already have been applied remotely.

## Current API surface

### Public
- `GET /health`
- `GET /v1/catalog?type=series&q=naruto&cursor=...` — published catalog, prefix search and 20 rows per page.
- `GET /v1/catalog/:slug` — published item, entries and ready media variants.

### Authenticated staff
- `POST /v1/auth/login`, `GET /v1/auth/me`, `POST /v1/staff-requests` (staff chooses their own username/password; owner approval is required), plus owner staff-management routes.
- `GET /v1/admin/catalog/items` — list catalog items (20 per page) for staff.
- `POST /v1/admin/catalog/items` — create a draft catalog item.
- `PATCH /v1/admin/catalog/items/:id` — edit title, synopsis, artwork URLs and year.
- `POST /v1/admin/catalog/items/:id/publish` or `/archive` — publish catalog metadata only after at least one media asset has been imported or is already publicly ready.\n- `POST /v1/admin/catalog/entries/:id/publish` — publish an episode/chapter entry only after its media has been imported or is already publicly ready.
- `POST /v1/admin/catalog/items/:id/entries` — create a season, episode, chapter or part.
- `PATCH /v1/admin/catalog/entries/:id` — edit season/episode/chapter metadata.
- `POST /v1/admin/upload-requests` — create a pending media collection request.
- `GET /v1/admin/upload-requests?cursor=...` — list pending/collecting requests, 20 per page.
- `GET /v1/admin/upload-requests/:id` — inspect files received for a request.
- `POST /v1/admin/upload-requests/:id/notify` — retry a channel notification when a bot is configured.
- `POST /v1/admin/media/:id/quality` — correct an automatically detected quality label.
- `POST /v1/admin/media/:id/replace` — replace a published variant with a pending upload of the same item/episode and quality, with an audit event.
- `POST /v1/admin/upload-requests/:id/confirm` — record the authorized approval and queue files for owner-side ingestion; does not publish or mark media ready.
- `POST /v1/admin/upload-requests/:id/cancel` — cancel a pending request.

Telegram integration routes are implemented in `src/telegram_routes.js`: `POST /v1/telegram/webhook`, `GET /v1/admin/telegram/status`, `POST /v1/admin/telegram/webhook/register`, and owner-only `GET /v1/admin/telegram/approved-requests` and `POST /v1/admin/telegram/media/:id/imported`. The request message includes an authorized **Done** callback; approval is mandatory before TDLib pull. Confirmation does not publish catalog items or mark assets ready. The owner app acknowledges successful local imports with size and SHA-256 metadata; this records ingestion only and explicitly does not make the file publicly playable. The public catalog may expose imported quality labels/sizes as disabled options, but only `status=ready` assets are public-ready. See `docs/TELEGRAM_BOT_SETUP.md` and `docs/CLOUDFLARE_CONFIGURATION_TEMPLATE.md`. The bot posts upload requests and ingests media replies into pending D1 rows. Confirmation fails safely when no media file has been registered for the request. See `docs/TELEGRAM_BOT_SETUP.md` for the later setup sequence.

## Security and operational notes
- Never commit credentials, Telegram bot tokens, Telegram API hashes, owner session files or Cloudflare secrets.
- New staff requests store each applicant's own PBKDF2 password hash and salt; approval creates an individual staff login. The historical `shared_password` column remains only for compatibility with any pre-existing legacy staff rows.
- New routes enforce role checks, bounded request bodies, prepared D1 statements and page-size limits.
- Audit events are append-only by application design; do not expose update/delete endpoints.
- No remote D1 migration, Worker deploy or Firebase production change has been performed by this rebuild.

## CI validation
GitHub Actions checks Worker JavaScript syntax and applies all D1 migrations to an ephemeral SQLite database. This does not validate remote Cloudflare configuration or deploy anything.


Optional artwork enrichment: `TMDB_API_KEY` belongs in Worker Secrets only, not in the APK or plain-text Wrangler vars. See the artwork policy in the Conan design document. IMDb official API access is licensed through AWS Data Exchange and is not assumed to be free.
