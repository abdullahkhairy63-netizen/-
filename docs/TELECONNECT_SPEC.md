# كونان المتحري الصغير — Product Specification

Status: approved implementation direction, clarified 2026-12-20.
Internal Android/engineering codename: TeleConnect.
Implementation branch: `feature/teleconnect-rebuild`.

## 1. Product identity

The product is **كونان المتحري الصغير**, not a generic TeleDrive app. Viewers browse the Conan catalog: episodes, movies, specials, OVAs/ONAs, manga, news/posts, search, favorites and the built-in player. TeleDrive-derived code is an internal storage/playback engine; its stock interface is not exposed.

## 2. Viewer Telegram access and playback

- Each viewer signs in to Telegram with their **own** account inside the Conan app when playback requires it.
- The viewer joins the private storage channel using their own account. Private-channel membership is required; do not bypass Telegram access controls.
- The viewer's TDLib session and database remain on that viewer's device, protected locally. Never send phone numbers, login codes, 2FA passwords, TDLib sessions or database keys to Cloudflare.
- The viewer's device reads the approved Telegram message bytes directly through TDLib and plays them inside the app. No Telegram link handoff or external player is the normal playback path.
- The owner account owns/configures the private storage channel but is **not** a runtime media origin. The owner's phone does not relay, download or re-upload viewer traffic and does not need to remain online.
- Cloudflare Worker/D1 coordinates catalog metadata, staff roles, bot approval state and APIs only. It must not proxy or carry video bytes.
- The Telegram Bot API `file_id` is not a TDLib file ID. Resolve media through the authenticated viewer's TDLib message/file APIs.
- App-level Telegram API ID/hash are developer configuration supplied once at build/deployment time; viewers enter only their own Telegram login details.

## 3. Owner, manager and staff hierarchy

- Exactly one owner exists. Owner-only central settings include storage-channel configuration, bot integration, platform policy and manager appointment.
- The owner may appoint one administrator/manager.
- The manager can review and approve/reject staff access requests, assign ordinary staff roles, view the staff roster and activate/deactivate ordinary staff accounts.
- The manager cannot appoint another manager, change the owner, access the owner's Telegram session, change owner-only platform settings or manage the owner's account.
- Staff have individual app usernames/passwords and assigned roles. Staff credentials are separate from Telegram login.
- Backend permissions are authoritative. Hiding a button is not security. Sensitive actions are audited and session versions are revoked after role/active changes.

## 4. Staff content workflow

Supported content includes episodes/qualities, movies, specials, manga volumes/chapters, news and posts.

1. Authorized staff create a tracked content/upload request in the app.
2. The bot posts the request to the private storage channel.
3. Staff reply with media against that exact request. The system correlates the request, uploader, channel and Telegram message references.
4. Staff mark the request complete. The bot validates the exact request and attachments, then records approval.
5. Only bot-approved media references enter the catalog's approved state.
6. Approval is not the same as public publication. The catalog record must still pass its required readiness/publication rules.
7. Only actual available qualities are shown. Never fabricate 480p/720p/1080p options when the corresponding media does not exist.
8. Replacements must not retire an existing working quality until the replacement has been validated.

## 5. Player and catalog behavior

- Viewer opens an episode/detail page before playback.
- Only video items show quality choices. Manga, images, text and news do not show video quality selectors.
- Show only the available qualities for the exact item.
- Selecting a quality opens the in-app player with that source. The player has no quality dropdown or in-player quality switching.
- Support seeking/range reads with bounded buffering and cancellation. Keep memory and network use reasonable on low-end Android devices.
- Catalog lists use pagination (20 records + Load More); avoid N+1 queries and unbounded responses.
- Preserve Conan product identity and previously agreed sections; do not replace the app with TeleDrive branding or a generic file browser.

## 6. Security and operational constraints

- Never store viewer Telegram credentials/session data on Cloudflare.
- Never expose the private channel or publish unapproved media.
- Bot token and webhook secret belong only in Cloudflare Worker secrets.
- Do not ask the user to paste secrets or login codes into chat.
- No R2, VPS, paid services, production Worker deployment, remote D1 migration, main merge or release without explicit approval.
- Keep the owner-controlled storage account separate from viewer accounts.
- Follow SPEC → PLAN → BUILD → TEST → REVIEW → SHIP and keep `PROJECT_STATE.md) current.

## 7. Acceptance tests

- Viewer signs in using their own Telegram account and joins the private channel.
- Playback works while the owner device is completely offline.
- Two independent viewer accounts can play and seek without sharing session data.
- No video bytes pass through Cloudflare.
- Invalid/unapproved message references cannot be played from the public catalog.
- Telegram login codes, phone numbers, 2FA passwords and session files remain local.
- Staff login is separate from Telegram login.
- Owner can appoint one manager; manager can approve ordinary staff but cannot create another manager or alter owner controls.
- Staff approvals correlate only to their exact upload request and channel messages.
- Available quality choices exactly match verified catalog media.
- Playback start, middle/end seeking, interrupted network, large MP4/MKV files and low-memory Android behavior are tested on real devices before release.
