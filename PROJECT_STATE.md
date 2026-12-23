# Project State — المتحري الصغير | Detective Conan
Updated: 2026-12-23

## Active project

- Android release target: `native/` (Kotlin + Jetpack Compose).
- Product identity: **المتحري الصغير | Detective Conan**. TeleConnect is an internal codename only.
- Active branch: `feature/detective-conan-mega-rebuild`.
- Backend: **Supabase only**. Cloudflare Worker/D1 are retired legacy code and must not be used or deployed.
- Main product is Conan-focused, not a general anime library.

## Agreed owner and storage setup

1. First owner signs into Telegram inside the app. The Telegram/TDLib session remains local to the owner's device.
2. The app creates one private Telegram storage channel using the owner's Telegram account and registers its channel ID and invite link in Supabase.
3. The bot does not create the channel and is not added automatically. The owner manually adds the bot as a channel administrator.
4. The app verifies the bot can publish channel posts before enabling uploads.
5. The owner can use the app as a normal viewer and open staff management from Settings.
6. Viewers sign into Telegram on their own devices and join the same private channel using the invite link fetched from Supabase. Their sessions remain local.

## Content workflow

- One private storage channel holds episodes, movies, manga, news, specials, OVA and events. No separate news channel.
- A manager/editor selects an existing numbered slot (episodes 1–1225, manga chapters 1–1000) or creates a standalone news/movie/special/event request.
- The bot posts a request in the storage channel with a **تم الرفع** button. Only one upload request can be active at a time to avoid ambiguous file matching.
- Staff upload files directly in the channel; they do not reply to the request message. Pressing the request-specific **تم الرفع** button (or sending `/done <request-id>`) closes only that upload session; an old button cannot complete a newer request.
- The bot reports only the files and quality labels actually received. Missing qualities are never fabricated.
- Authorized staff review, approve/reject, verify and publish inside the app. Telegram callback approvals are not used.
- Supabase stores metadata and Telegram message references. Media bytes stay in Telegram and are read by each viewer's own TDLib session.

## Roles

- One owner.
- At most one administrator/manager, appointed by the owner.
- Editors can create content requests and participate in review.
- Moderators and viewers have restricted permissions.
- Staff passwords are managed by Supabase Auth. The native app stores refreshable staff sessions encrypted with Android Keystore.

## Implemented in source on this branch

- Supabase owner status/bootstrap and storage-channel registration functions.
- Owner-created private channel flow without automatic bot addition.
- Manual bot-admin verification and Supabase invite lookup for viewers.
- Single-channel Telegram webhook intake with direct uploads, deduplication, media metadata and Done completion.
- Supabase content request/review/verification/publication Edge Function and service-only database RPCs.
- Native staff panel migrated from Cloudflare endpoints to Supabase Auth/Edge Functions, including encrypted session persistence.
- Conan events section added to the Supabase-backed viewer catalog.
- Humanitarian footer restored in the app.

## Live Supabase snapshot (read-only inspection, 2026-12-23)

- Applied migrations currently end at `20261223062000_staff_and_workflow_fk_indexes`.
- Live Edge Functions: `staff-access` version 7 and `telegram-webhook` version 5.
- The live `telegram-webhook` is still the previous implementation: it expects the old news-channel/approver configuration and reply-based uploads.
- `storage-channel` and `content-workflow` are not deployed yet.
- `public.telegram_storage_config` and the new content workflow RPCs do not exist in the live database yet.
- The current catalog tables have zero catalog items, entries or media; there are no active content requests. The new migration will add only the two structural Conan roots, not fake episodes.
- The user already confirmed the bot token and webhook secret are in Supabase Secrets. Do not ask to add them again. The new source does not require `TELEGRAM_NEWS_CHAT_ID` or `TELEGRAM_APPROVER_IDS`.

## Not yet live or verified

- The two new migrations and the updated/new Edge Functions are committed as source only; they have **not** been applied/deployed to the Supabase project.
- Telegram's production webhook has not been changed.
- The full request → direct upload → request-specific Done → review → verify → publish workflow has not yet been tested against the live bot/channel.
- Native Android CI run #376 passed: all four Supabase Edge Functions passed `deno check`, the Android debug APK built, and the `teleconnect-native-debug` artifact uploaded. Real-device login, channel membership and playback tests remain outstanding.
- Real-device Telegram login, channel membership, LibVLC playback, seek and interruption tests remain outstanding.
- Profile/avatar, comments, ratings, notification parity, offline manga/downloads and full event/profile features still need implementation and tests.

## Release boundaries

- Do not modify `main` or change signing keys.
- Do not deploy Supabase migrations/functions or change the production Telegram webhook without explicit approval.
- Do not publish a release APK until latest CI and real-device acceptance tests pass.
- No paid infrastructure is introduced without approval.
