# Telegram bot integration — Conan the Little Detective

Status: implementation is prepared on `feature/teleconnect-rebuild`. The live bot, Cloudflare secrets, webhook and owner account have **not** been configured or tested.

## Product roles

- The platform has one owner, created once through the protected first-owner bootstrap.
- The owner creates the private Telegram storage channel from the app using their own Telegram account. The Worker verifies the Telegram identity and channel creator, then locks owner bootstrap permanently.
- The platform bot is added to that channel as an administrator with only the permissions needed to post request messages.
- The owner can inspect bot webhook status and request webhook registration from the owner-only section of the in-app management dashboard.
- Administrators/managers and ordinary staff cannot access bot configuration controls.

## Content workflow

1. Authorized staff create a content/upload request in the app.
2. The Worker asks the Telegram bot to post the request in the owner's private storage channel.
3. Staff upload the media as replies to the exact request message. The webhook correlates the channel, request message and uploaded Telegram message.
4. The bot presents the approval action. Only server-authorized Telegram user IDs, including the verified owner where configured by the approval logic, can approve.
5. Approval is recorded as an immutable audit event. Approval does not invent media qualities or bypass publication/readiness rules.
6. Only published catalog entries with approved Telegram media references appear to viewers.
7. Each viewer signs in to Telegram with their own account and joins the private channel. The viewer's own TDLib session reads the approved message directly and plays it in-app.
8. The owner's phone is not a media relay. Cloudflare handles metadata, roles, approvals and APIs only; video bytes travel from Telegram to the viewer's device.

## Cloudflare configuration (later setup stage)

Worker variables:
- `TELEGRAM_BOT_USERNAME`: bot username without `@`.
- `TELEGRAM_WEBHOOK_URL`: deployed Worker URL ending in `/v1/telegram/webhook`.
- `TELEGRAM_APPROVER_IDS`: comma-separated numeric Telegram user IDs for additional authorized approvers, if needed.
- `ALLOWED_ORIGINS`: allowed app/site origins.
- The storage channel is bound to the verified owner record in D1 during first-owner setup. Do not guess or hardcode a channel ID.

Worker secrets (never commit or place in the APK):
- `TELEGRAM_BOT_TOKEN`: token from BotFather.
- `TELEGRAM_WEBHOOK_SECRET`: random secret used to authenticate Telegram webhook requests.
- `BOOTSTRAP_TOKEN`: one-time first-owner bootstrap secret.
- `SESSION_SECRET`: signing secret for staff sessions.

The app must never ask the user to paste the bot token or webhook secret. The owner dashboard only checks status and requests registration; secret values remain in Cloudflare.

## Owner dashboard actions

After the Worker and D1 are intentionally configured and deployed, the owner signs in to the in-app management screen and can:
- Check Telegram webhook status, pending update count, and Telegram's last webhook error.
- Verify that the registered webhook URL matches the currently configured Worker URL (not merely that some webhook exists).
- See whether the one-time owner account and private storage channel are configured, including the owner Telegram ID and channel ID (the private invite link is never returned by this status endpoint).
- Verify whether the platform bot is currently an administrator in the owner's private storage channel.
- Request or correct webhook registration.

The Worker endpoints are owner-only:
- `GET /v1/admin/telegram/status`
- `POST /v1/admin/telegram/webhook/register`

Webhook registration requires the bot token, webhook secret and webhook URL to exist as Cloudflare configuration. It subscribes to `message`, `channel_post`, `edited_channel_post` and `callback_query` updates. The bot answers private-chat `/start` and `/help` commands; group messages and unrelated private messages are ignored. Media must still be uploaded as replies to request messages in the private storage channel.

## Security and release gates

- Never send the bot token, webhook secret, bootstrap token, session secret, Telegram login code, 2FA password, API hash or TDLib session in chat or source code.
- Keep the bot's channel permissions to the minimum required.
- Keep the private channel private; viewers must join using their own Telegram account.
- Bot API file IDs are not TDLib file IDs. The app resolves channel/message media through the viewer's authenticated TDLib session.
- Do not deploy the Worker, apply remote D1 migrations or register the webhook until the owner explicitly approves the setup stage.
- End-to-end testing still requires a real test bot, configured Cloudflare secrets, the private owner channel, and independent owner/viewer Telegram accounts.
