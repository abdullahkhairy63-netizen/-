# Cloudflare configuration template — Conan app

Preparation checklist only. It does not deploy the Worker, create a D1 database, apply remote migrations or change Cloudflare resources.

- Worker name: `teleconnect-api`
- Wrangler config: `cloudflare/worker/wrangler.toml`
- D1 database name expected by Wrangler and the manual deploy workflow: `teleconnect-db`
- Internal project codename: TeleConnect
- Public app identity: `المتحري الصغير`

## 1. GitHub connection

Connect the existing repository `abdullahkhairy63-netizen/-` and select branch `feature/teleconnect-rebuild` for the initial preview/review workflow.

- Root directory: `cloudflare/worker`
- Configuration: use the committed `wrangler.toml`
- Worker entry point: `src/index.js`
- Do not connect `main` as a production deployment branch yet.
- Do not trigger a production deployment until D1 is created, its ID is saved in Wrangler, required secrets are configured, and the owner explicitly approves deployment.

The repository's `.github/workflows/cloudflare-deploy.yml` is manual-only (`workflow_dispatch`). It applies remote D1 migrations and deploys the Worker, so do not run it until the configuration checklist is complete.

## 2. D1 database

Create a D1 database named exactly `teleconnect-db` in the same Cloudflare account as the Worker. Copy its real database ID into `database_id` in `cloudflare/worker/wrangler.toml`.

The current value `REPLACE_WITH_CLOUDFLARE_D1_DATABASE_ID` is intentionally a placeholder. Never guess an ID. Do not run remote migrations until the owner explicitly approves.

Migrations are forward-only. The current feature branch includes:
- `0001_initial.sql` through `0008_media_replacement_tracking.sql`
- `0009_platform_owner_bootstrap.sql`
- `0010_single_manager.sql`

## 3. Worker Variables

Add these under Worker → Settings → Variables and Secrets → Variables when the Worker is intentionally configured:

| Variable | Value |
|---|---|
| `TELEGRAM_STORAGE_CHAT_ID` | Numeric private-channel ID (normally starts with `-100`); after bootstrap the authoritative value is stored in D1 |
| `TELEGRAM_WEBHOOK_URL` | Full Worker URL ending in `/v1/telegram/webhook` |
| `TELEGRAM_APPROVER_IDS` | Comma-separated numeric Telegram IDs allowed to approve uploads |
| `ALLOWED_ORIGINS` | Allowed browser/app origins, comma-separated |

Only the owner and explicitly delegated approvers should be listed in `TELEGRAM_APPROVER_IDS`. Do not add upload staff by default.

## 4. Worker Secrets

Add these under Worker → Settings → Variables and Secrets → Secrets. Never commit them, add them as plain Variables, or send them in chat.

| Secret | Purpose |
|---|---|
| `SESSION_SECRET` | Signs staff API sessions; required for Worker startup |
| `BOOTSTRAP_TOKEN` | One-time secret required to establish the first platform owner |
| `TELEGRAM_BOT_TOKEN` | Token from BotFather; used by the Worker-hosted bot integration |
| `TELEGRAM_WEBHOOK_SECRET` | Authenticates incoming Telegram webhook requests |
| `TMDB_API_KEY` | Optional artwork metadata lookup; only if separately approved |

Generate separate high-entropy values for the session, bootstrap and webhook secrets. After the first owner is successfully established, remove `BOOTSTRAP_TOKEN` from Worker Secrets; the backend also locks owner creation in D1.

## 5. Bot workflow — code is in this repository

A separate server/VPS is not needed. The Telegram bot logic runs inside the Cloudflare Worker:
- sends upload-request messages to the private storage channel;
- indexes staff media replies to the exact request message;
- presents an approval button;
- checks approver Telegram IDs server-side and records immutable approvals;
- exposes approved messages to the owner's local TDLib import queue.

The bot does not transfer video bytes. The app's TDLib session handles media import/playback. The Bot API token alone does not configure the integration; the Worker secrets, channel, approver IDs and webhook registration are also required.

After deployment is explicitly approved:
1. Create the bot with BotFather if it has not already been created.
2. Add it as a channel administrator with only the permissions needed to post messages.
3. Add trusted uploader accounts to the channel and restrict posting appropriately.
4. Set the Worker Variables and Secrets above.
5. Use the owner-only endpoint `POST /v1/admin/telegram/webhook/register`.
6. Verify with `GET /v1/admin/telegram/status`.

## 6. Keep disabled until approved

- No production deployment or remote migration before explicit approval.
- No R2, paid storage, VPS, or other billable service without explicit approval.
- No video bytes are proxied through Cloudflare.
- Never put Telegram tokens, API hashes, login codes, 2FA passwords, or TDLib session files in GitHub or ChatGPT.

## Separate news channel (optional)

Set Worker variable `TELEGRAM_NEWS_CHANNEL_ID` to the numeric ID of the news channel (not the storage channel). Add the platform bot as an administrator with permission to post. Existing owner and TELEGRAM_APPROVER_IDS determine who may approve. Never use the storage channel as the news channel. No extra bot token is needed.

After the owner explicitly approves deployment, apply migrations including 0011 and register the webhook from the owner dashboard. Publish a text post or caption in the news channel. The bot stages the text and posts an approval button. Only after an authorized approval does it appear in the public /v1/news API. Edits to source posts are not automatically published; submit a new post for review. Media attachments are not copied by this initial text-only integration. Test with a real channel and viewer before release. No deployment or remote migration is performed by this change.
