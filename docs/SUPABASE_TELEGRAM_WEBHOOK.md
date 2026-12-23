# Supabase Telegram webhook

The Telegram webhook is implemented as a Supabase Edge Function. It does not use Cloudflare or D1.

## Required Edge Function secrets

- `TELEGRAM_BOT_TOKEN`: token for the dedicated app bot.
- `TELEGRAM_WEBHOOK_SECRET`: random secret (1–256 chars, Telegram header-safe).
- `TELEGRAM_NEWS_CHAT_ID`: numeric chat ID of the designated news channel.
- `TELEGRAM_APPROVER_IDS`: comma-separated Telegram numeric user IDs allowed to press the news approval button.

Supabase supplies `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` to Edge Functions. Never put the service-role key or bot token in Flutter, Git, or public app config.

## Webhook behavior

- Accepts Telegram channel posts only from the configured news channel and only when they reply to a registered news request message.
- Stores the first line as the news title and the full message/caption as the submission body.
- Deduplicates Telegram updates by `update_id` and submissions by chat/message ID.
- Approval callback records who approved and changes the request to `approved`; it does not verify or publish the news.
- Unknown chats, unrelated messages, unauthorized approvers, and invalid callbacks are ignored/rejected.
- No Telegram polling is used; do not call `getUpdates` while a webhook is configured.

## Deployment checklist

1. Add the four secrets above in Supabase Edge Function secrets.
2. The `telegram-webhook` Edge Function is already deployed with JWT gateway verification disabled; the function validates Telegram's secret-token header itself.
3. Set Telegram's webhook URL to `https://bowimjcgqkdaxnsbnuca.supabase.co/functions/v1/telegram-webhook` and pass the same secret as Telegram's `secret_token`.
4. Verify using a test channel/request before switching the production bot.
5. Do not register or change the production bot webhook until the owner explicitly approves the final test.

This function currently handles news intake and Telegram approval. Admin verification and explicit publication are separate follow-up endpoints and must not be conflated with bot approval.
