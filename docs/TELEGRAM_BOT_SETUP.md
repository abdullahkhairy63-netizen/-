# Telegram bot and storage channel setup — TeleConnect

Status: backend webhook and channel workflow code is present on `feature/teleconnect-rebuild`. Do not create the bot or configure Cloudflare yet. First complete the native/backend CI and deploy the reviewed Worker deliberately.

## What the bot will do
- Post a formatted upload request into the private storage channel when staff creates a request in TeleConnect.
- Receive channel posts that are replies to that request.
- Store the Telegram chat/message/file references as pending media rows.
- Detect common quality labels from captions or filenames (2160p/4K, 1440p/2K, 1080p, 720p, 480p, 360p). Unknown labels remain `غير محدد` for staff correction.
- Ignore unrelated channel messages and duplicate Telegram update IDs.
- Keep received files pending until an authorized staff member confirms publication.

## Required setup when requested
1. Create a bot with Telegram's official `@BotFather` and keep the bot token private.
2. Add the bot as an administrator to the private storage channel, with permission to post messages and receive channel posts.
3. Configure the Worker variables:
   - `TELEGRAM_STORAGE_CHAT_ID`: channel chat ID (usually a negative ID for a channel).
   - `TELEGRAM_WEBHOOK_URL`: the deployed Worker URL ending in `/v1/telegram/webhook`.
4. Configure Worker secrets:
   - `TELEGRAM_BOT_TOKEN`: token from BotFather.
   - `TELEGRAM_WEBHOOK_SECRET`: a separate random 32+ character value using only letters, numbers, underscores or hyphens.
5. Sign in as the TeleConnect owner and call `POST /v1/admin/telegram/webhook/register`.
6. Verify with `GET /v1/admin/telegram/status`.

## Security rules
- Never send the bot token, webhook secret, Telegram login code, 2FA password or TDLib session to ChatGPT or commit them to Git.
- The bot token belongs only in Cloudflare Worker Secrets.
- The owner's Telegram/TDLib session stays local on the Android device and is separate from the bot identity.
- Only channel administrators can post media into the storage channel. Keep channel posting access limited to trusted upload staff.
- Upload files as replies to the bot's request message. Unrelated posts are ignored.
- Do not set the webhook or use the bot against production until the Worker deployment and endpoint review are complete.

## Current limitation
The webhook records Telegram file references and metadata. It does not yet prove that the owner's TDLib client can index, download, seek or stream those same channel uploads. That interoperability test is a hard release gate.
