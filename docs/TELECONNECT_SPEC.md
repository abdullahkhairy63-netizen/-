# المتحري الصغير | Detective Conan — Product Specification

Status: current agreed direction, 2026-12-23.
Android release target: `native/` (Kotlin + Jetpack Compose).
Internal engineering codename: TeleConnect.
Active branch: `feature/detective-conan-mega-rebuild`.

This document supersedes earlier Cloudflare, separate-news-channel and reply-thread designs. The authoritative implementation status is in `PROJECT_STATE.md`.

## 1. Product identity

The product is **المتحري الصغير | Detective Conan**, focused on Detective Conan. It is not a generic anime library or a TeleDrive file browser.

Viewer sections include episodes, manga, movies, specials/OVA, news and characters. Events, posts and quizzes are excluded from top-level navigation. The app keeps the approved Conan visual identity and built-in player.

## 2. Backend and storage

- Supabase is the only approved application backend.
- Cloudflare Worker/D1 are legacy and must not be called by the active app or deployed.
- One private Telegram storage channel is used for episodes, manga, movies, specials, news and events. There is no separate news channel.
- Supabase stores catalog metadata, staff roles, workflow state and Telegram message references. Media bytes remain in Telegram.
- Each viewer signs in to Telegram on their own device and reads approved channel messages through their own TDLib session. Telegram credentials and TDLib databases remain local.
- The app plays media internally through the bundled LibVLC player; no Telegram UI or external player handoff is the normal playback path.

## 3. First owner setup

1. The owner signs into Telegram inside the app.
2. The app creates the private storage channel using the owner's Telegram/TDLib session.
3. The app saves the channel ID and invite link to Supabase automatically. The owner never types a channel ID.
4. The bot does not create the channel and is not added automatically.
5. The owner manually adds the bot as a channel administrator with permission to publish messages.
6. The app verifies the bot through Telegram's API and marks the channel ready.
7. The owner enters the app as a normal viewer and opens staff management from Settings when needed.
8. Owner and staff app sessions are persisted securely; viewer Telegram sessions remain local to the device.

## 4. Roles and access

- Exactly one owner.
- At most one administrator/manager appointed by the owner.
- Editors can submit content requests and participate in permitted review steps.
- Moderators and viewers have restricted permissions.
- Staff use individual Supabase Auth accounts. The manager can approve ordinary staff access and manage delegated roles, but cannot appoint a second administrator, change the owner or access owner-only settings.
- Server-side role checks are authoritative; UI hiding is not a security boundary.

## 5. Content upload and publication

1. An authorized owner, administrator or editor selects a numbered slot or creates a standalone news/movie/special/event request in the app.
2. The app creates the request in Supabase and the bot posts a request-specific prompt in the single storage channel.
3. Only one upload request is active at a time. Staff upload files directly as channel posts; they do not reply to the request message.
4. The prompt includes a request-specific **تم الرفع** button. The bot accepts that exact request ID only; an old button cannot finish a newer request.
5. Staff may upload one, two or three qualities. The webhook records only actual received Telegram messages, filenames, sizes, dimensions and detected quality labels.
6. When finished, staff press **تم الرفع** (or send `/done <request-id>`). The bot displays the received file count and actual quality labels. Missing qualities are never invented.
7. The app's authorized reviewers approve or reject the request, verify its files, then publish it. Telegram callback approvals are not used.
8. Publication creates approved catalog media references. Only published catalog records and approved media are visible to viewers.
9. Verified replacement media updates an existing quality atomically; the old working variant remains until the replacement is verified and published.

## 6. Catalog and viewer behavior

- The catalog starts without fake content. Only structural roots for the Conan episode and manga indexes are seeded.
- The viewer sees episode slots 1–1225 and manga chapter slots 1–1000; empty slots say `لا شيء هنا`.
- The next episode shortcut starts at 1226 and advances from the highest published episode.
- Lists load 20 records at a time and cache pages briefly; no repeated full-catalog scans.
- Show only qualities backed by actual approved Telegram media.
- Preserve playback progress and support seek, bounded buffering and recovery from network interruptions.
- Profile/avatar, comments, ratings, notifications, offline manga/downloads and full real-device playback acceptance remain release gates until implemented and tested.

## 7. Secrets and release safety

- Android contains only the Supabase URL and publishable key.
- `TELEGRAM_BOT_TOKEN`, `TELEGRAM_WEBHOOK_SECRET`, `OWNER_BOOTSTRAP_SECRET` and `STAFF_SHARED_PASSWORD` remain in Supabase Edge Function secrets.
- No `TELEGRAM_NEWS_CHAT_ID` or `TELEGRAM_APPROVER_IDS` is required by the new architecture.
- Never paste secrets, Telegram login codes, 2FA passwords or TDLib session data into chat or source control.
- Do not merge to `main`, deploy migrations/functions, change the production Telegram webhook, alter signing keys or publish a release APK without explicit approval.
