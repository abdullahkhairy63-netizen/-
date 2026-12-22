# TeleConnect API — Cloudflare Worker

This Worker is the backend for the Conan Android app. It is being prepared on the feature branch; repository changes do not deploy the Worker or alter live Cloudflare resources.

## Architecture
- Cloudflare Workers + D1 provide the API and metadata layer.
- Public viewers browse only the published catalog.
- Staff actions require authenticated sessions and server-side role checks.
- Telegram Bot API integration runs inside this Worker. The bot token exists only as a Cloudflare Worker secret.
- The owner's TDLib session remains local to the Android app and is never sent to this Worker.
- Telegram Bot API file IDs and TDLib file IDs are not assumed to be interchangeable. The upload → channel update → TDLib indexing → playback path must be proven before production.

## Current D1 migrations
- `0001_initial.sql` through `0008_media_replacement_tracking.sql`: staff, catalog, upload, media and audit schema.
- `0009_platform_owner_bootstrap.sql`: one-time platform owner and private storage channel record.
- `0010_single_manager.sql` through `0013_episode_external_playback.sql`: manager limits and episode routing.
- `0014_telegram_news_approval.sql`: channel-sourced news submissions and bot approval state.

Migrations are forward-only. Never rewrite migrations that may already have been applied remotely.

## Telegram bot workflow
The bot is not a separate app or VPS process. Its webhook and message-handling code is part of `src/telegram_routes.js`:
1. Staff create an upload request in the app.
2. The Worker sends the request to the configured private channel.
3. Upload staff reply to that exact request message with media.
4. The bot webhook indexes the message and its Telegram metadata in D1.
5. An authorized approver presses the approval button; the Worker verifies the Telegram user ID and records an immutable approval.
6. The owner's local TDLib session pulls approved media. The bot never transfers media bytes.

The token from BotFather is not sufficient by itself. Configure `TELEGRAM_BOT_TOKEN`, `TELEGRAM_WEBHOOK_SECRET`, `SESSION_SECRET`, and the one-time `BOOTSTRAP_TOKEN` as Worker Secrets. Configure the webhook URL, approver IDs and channel ID as Variables. Follow `docs/TELEGRAM_BOT_SETUP.md` and `docs/CLOUDFLARE_CONFIGURATION_TEMPLATE.md`.

## Telegram news channel workflow
- Set `TELEGRAM_NEWS_CHANNEL_ID` to the numeric ID of a dedicated news-source channel (keep it separate from the private media storage channel); add the bot as an administrator with permission to post messages.
- Each new channel post with text or a caption is saved as a draft and receives approval/rejection buttons from the bot.
- Only an authorized Telegram approver can publish it. Rejected or pending posts never appear in the public catalog.
- Approved text is shown in the in-app news reader. Photo posts are served through the Worker image endpoint; the bot token remains server-side.
- News cannot be created or published manually from the admin panel.

## Current API surface

### Public
- `GET /health`
- `GET /v1/catalog?type=series&q=naruto&cursor=...` — published catalog, prefix search and 20 rows per page.
- `GET /v1/catalog/:slug` — published item, entries and ready media variants.
- `GET /v1/news` — published Telegram-channel news only.
- `GET /v1/news/:slug/image` — approved Telegram news cover image, streamed through the Worker.

### Authenticated staff
- `POST /v1/auth/login`, `GET /v1/auth/me`, `POST /v1/staff-requests`.
- Owner staff-management routes and role-restricted catalog/media routes.
- `POST /v1/admin/upload-requests`, `GET /v1/admin/upload-requests`, `POST /v1/admin/upload-requests/:id/confirm`.
- Owner-only Telegram queue and import acknowledgement routes.

## Security and operational notes
- Never commit credentials, Telegram bot tokens, Telegram API hashes, owner session files or Cloudflare secrets.
- New staff requests store each applicant's own PBKDF2 password hash and salt.
- Audit events and Telegram approvals are append-only by database triggers.
- The Worker does not run TDLib and never proxies video bytes.
- No remote D1 migration or Worker production deployment has been performed by this rebuild.

## CI validation
GitHub Actions checks Worker JavaScript syntax, tests Telegram webhook and permission behavior, and applies all D1 migrations to an ephemeral SQLite database. This does not validate remote Cloudflare configuration or deploy anything.
