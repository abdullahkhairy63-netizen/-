# Telegram bot and storage channel setup — TeleConnect

Status: bot approval workflow is implemented on `feature/teleconnect-rebuild`. Do not deploy until the Worker CI and the media-pull integration are reviewed.

## Exact workflow
1. A staff member creates an episode/quality request in TeleConnect.
2. The Worker asks the bot to post the request in the configured private storage channel.
3. Upload staff reply to that request with each quality file (for example 360p, 480p, 720p). The webhook only indexes replies to the exact request message.
4. An authorized approver presses **✅ تم — اعتماد الملفات والسماح بالسحب** on the bot's request message.
5. The Worker verifies the Telegram user ID, channel, request ID, original request message ID, and that at least one file was received. It records an immutable approval row.
6. Only after that approval may the owner's TeleDrive-derived TDLib client fetch the approved request and pull its files. The bot does not upload, download, or move media.
7. Files remain unpublished until the app has successfully imported/verified the media and the owner completes the publication step.

The callback is idempotent. Unauthorized users cannot approve. Pressing Done before any file arrives is rejected. Duplicate Telegram updates are ignored.

## Cloudflare configuration
Worker variables:
- `TELEGRAM_STORAGE_CHAT_ID`: private channel numeric chat ID (normally starts with `-100`).
- `TELEGRAM_WEBHOOK_URL`: deployed Worker URL ending in `/v1/telegram/webhook`.
- `TELEGRAM_APPROVER_IDS`: comma-separated numeric Telegram user IDs allowed to approve, e.g. `123456789,987654321`.
- `ALLOWED_ORIGINS`: app/site origins.

Worker secrets (never commit these):
- `TELEGRAM_BOT_TOKEN`: token from BotFather.
- `TELEGRAM_WEBHOOK_SECRET`: random 32+ character secret.

Use the Cloudflare dashboard to add the two secrets. Do not place the bot token in the repository, Android app, or chat. `wrangler.toml` contains variable placeholders only.

## Register and verify
After the Worker is intentionally deployed and D1 migration `0006_telegram_upload_approvals.sql` is applied, sign in as owner and call:
- `POST /v1/admin/telegram/webhook/register`
- `GET /v1/admin/telegram/status`
- `GET /v1/admin/telegram/approved-requests` (owner-only queue for the TDLib pull client)

Set webhook updates to include `channel_post`, `edited_channel_post`, and `callback_query`.

## Security
- Never send the bot token, webhook secret, Telegram login code, 2FA password, API hash, or TDLib session to ChatGPT or commit them.
- Keep the bot as a channel administrator with only the permissions it needs to post request messages.
- Restrict channel posting to trusted upload staff.
- Approver IDs are checked server-side; knowing the callback data is not sufficient.
- Bot API file IDs are not treated as TDLib file IDs. The app resolves the channel/message through its own signed-in TDLib session.
- The Worker does not run TDLib and the bot never performs media transfers.

## Remaining integration gate
The owner TDLib pull/import pipeline and public byte-range playback source still need implementation and real-device testing. The approval queue endpoint is present, but this does not by itself mean files can already be streamed to anonymous viewers.


For the exact separation of Cloudflare Variables, Worker Secrets and D1 setup, use [CLOUDFLARE_CONFIGURATION_TEMPLATE.md](CLOUDFLARE_CONFIGURATION_TEMPLATE.md). It is a setup template only; do not deploy or apply remote migrations until the owner approves.
