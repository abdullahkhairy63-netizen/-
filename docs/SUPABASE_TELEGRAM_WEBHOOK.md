# Supabase Telegram storage channel

The Conan app uses **one private Telegram storage channel** for episodes, movies, manga, news, specials, OVA and events. There is no separate news channel and no Telegram approver-ID list.

## Secrets already configured

- `TELEGRAM_BOT_TOKEN`: the app bot token, held only in Supabase Edge Function secrets.
- `TELEGRAM_WEBHOOK_SECRET`: the random Telegram webhook header secret.

The webhook does not read `TELEGRAM_NEWS_CHAT_ID` or `TELEGRAM_APPROVER_IDS`. The storage channel ID and invite link are saved in `public.telegram_storage_config` by the owner after the app creates the private channel through the owner's local TDLib session.

## Setup and upload flow

1. The owner signs in to Telegram inside the app.
2. The app creates the private storage channel under the owner's Telegram account and registers its chat ID and invite link with Supabase.
3. The owner manually adds the bot as a channel administrator with permission to publish messages, then presses **تحقق من البوت** in the app.
4. A manager/editor selects a Conan episode/chapter slot or creates a news/movie/special/event request in the app.
5. The bot posts one upload request in the same storage channel and displays a **تم الرفع** button.
6. Staff upload files directly as channel posts. They do not reply to the request message. Only one upload request may be active at a time, so every file is correlated unambiguously.
7. When uploads are complete, staff press the request-specific **تم الرفع** button (or send `/done <request-id>` using the ID shown in the prompt). The bot displays the number of received files and the quality labels actually detected from captions/filenames. Missing qualities are never invented.
8. The app's authorized staff review, approve, verify and publish the content. Telegram callback approvals are not used.

The webhook stores Telegram message references and metadata only. Media bytes remain in Telegram and are resolved by each viewer's own TDLib session.

## Deployment boundary

The source changes are not a production deployment. The live project still runs `telegram-webhook` v5 and `staff-access` v7, and the new migrations are not applied. Keep the production webhook unchanged until the migrations and Edge Functions have been reviewed, deployed and tested. Never put the bot token, service-role key, owner session or bootstrap secret in Flutter/Android source or Git.
