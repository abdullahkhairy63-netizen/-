# Supabase Telegram storage channel

The Conan app uses **one private Telegram storage channel** for episodes, movies, manga, news, specials and events. There is no separate news channel and no list of Telegram approver IDs.

## Secrets already configured

- `TELEGRAM_BOT_TOKEN`: the app bot token. Keep it in Supabase Edge Function secrets only.
- `TELEGRAM_WEBHOOK_SECRET`: the random Telegram webhook header secret.

The webhook no longer reads `TELEGRAM_NEWS_CHAT_ID` or `TELEGRAM_APPROVER_IDS`. The storage channel ID is saved in `public.telegram_storage_config` by the owner after the app's Telegram/TeleDrive client creates or connects the private channel. Do not ask the owner to copy a chat ID into a secret.

## Intended flow

1. The owner signs into the app and completes the in-app Telegram/TeleDrive channel setup.
2. After the client has created or connected the private channel, it registers the returned channel ID through the owner-only `storage-channel` Edge Function.
3. The owner manually adds the app bot as a channel administrator. The bot does not create the channel.
4. The app creates a content request linked to an exact catalog slot and sends the request message to this same channel.
5. Staff upload one or more actual files as replies to that request. The webhook records the Telegram message coordinates, media type, available file metadata and any detected quality label. It does not invent missing qualities.
6. Review, approval, verification and publication are handled in the app's administration workflow. Telegram callback buttons and Telegram approver-ID secrets are not used.

The Telegram webhook reads the active channel ID from Supabase, deduplicates updates, and accepts only replies linked to a registered content request. Media bytes remain in Telegram; the webhook stores metadata only.

## Deployment boundary

The source changes are not a production deployment. Keep the current bot webhook unchanged until the owner explicitly approves an end-to-end test. Never put the bot token, service-role key, owner session, or bootstrap secret in Flutter or Git.
