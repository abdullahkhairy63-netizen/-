# Cloudflare configuration template — Conan app

This is a preparation checklist only. It does not deploy the Worker, create a D1 database, apply remote migrations or change Cloudflare account resources.

Worker name in the current Wrangler config: `teleconnect-api`.
Internal project codename: TeleConnect.
Public app identity: `المتحري الصغير`.

## 1. Cloudflare Worker Variables

Add these under Worker → Settings → Variables and Secrets → Variables after the Worker has been reviewed and intentionally deployed:

| Variable | Value |
|---|---|
| `TELEGRAM_STORAGE_CHAT_ID` | Numeric ID of the private channel, usually beginning with `-100` |
| `TELEGRAM_WEBHOOK_URL` | Full deployed Worker URL ending in `/v1/telegram/webhook` |
| `TELEGRAM_APPROVER_IDS` | Comma-separated numeric Telegram IDs permitted to approve upload requests |
| `ALLOWED_ORIGINS` | App/site origins, comma-separated; keep empty only for clients that do not send browser CORS requests |

The owner and any explicitly delegated manager/approver should be the only people included in `TELEGRAM_APPROVER_IDS`. Do not add all upload staff.

## 2. Cloudflare Worker Secrets

Add these under Worker → Settings → Variables and Secrets → Secrets. Never add them as plain Variables, never commit them, and never send them in chat.

| Secret | Purpose |
|---|---|
| `TELEGRAM_BOT_TOKEN` | Token created through BotFather |
| `TELEGRAM_WEBHOOK_SECRET` | Random high-entropy secret used to authenticate Telegram webhook requests |
| `TMDB_API_KEY` | Optional non-commercial artwork metadata lookup key; add only after the owner obtains and approves it |

IMDb API credentials are not included in this template because official access is licensed through AWS Data Exchange and requires separate subscription/onboarding. Do not paste AWS credentials or IMDb API keys into the Android app.

## 3. D1 database

The current `wrangler.toml` has a placeholder `database_id`. It must be replaced only after the owner creates/selects the intended D1 database. Do not guess an ID or run remote migrations automatically.

Migrations currently present in the feature branch:
- `0001_initial.sql`
- `0002_shared_staff_password.sql` (legacy compatibility)
- `0003_teleconnect_catalog_media.sql`
- `0004_media_file_metadata.sql`
- `0005_audit_events_immutable.sql`
- `0006_telegram_upload_approvals.sql`

Review the full migration set and run local CI first. Apply migrations remotely only after explicit owner approval.

## 4. Bot and channel preparation (later)

When the Worker and app workflow are ready:
1. Owner creates the bot in BotFather.
2. Owner creates/selects the private storage channel.
3. Add the bot as channel admin with only the permissions required to post request messages and receive channel updates.
4. Restrict file posting to trusted upload staff.
5. Record the channel numeric ID and Telegram numeric IDs of approved approvers.
6. Add the token and webhook secret as Worker Secrets; add IDs/URL as Variables.
7. Register and verify the webhook from the owner-only management flow.

The bot is a workflow/approval gate. It does not store, download or move the media files. The owner's TeleDrive-derived client resolves and pulls the exact approved channel messages.

## 5. Do not configure yet

- Do not paste credentials into GitHub files or ChatGPT.
- Do not deploy the Worker or apply remote D1 migrations without explicit approval.
- Do not enable R2, paid storage, a VPS or any billable service without explicit approval.
- Do not configure the bot before the latest Worker/native CI and owner authorization flow have been reviewed.
- Cloudflare is metadata/auth/bot orchestration only; it does not proxy video bytes. Direct playback must be verified on viewer devices using each viewer's TDLib session and the private-channel membership flow.
