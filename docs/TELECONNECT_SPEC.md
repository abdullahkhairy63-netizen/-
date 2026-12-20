# كونان المتحري الصغير — Product Specification

Status: product direction clarified by the owner on 2026-12-20.
Internal Android/engineering codename: TeleConnect.
Target: Android-first Conan media application, implemented on `feature/teleconnect-rebuild`.

## 1. Product identity and normal viewer experience

This is the **كونان المتحري الصغير** application. It is not a generic TeleDrive client and must not present itself to ordinary users as a cloud-drive product.

The ordinary viewer opens a familiar Conan app and sees:
- Episodes and episode details.
- Manga volumes and chapters.
- News and editorial posts.
- Movies, specials, OVAs and ONAs.
- Search, categories, favorites/watch history, available quality choices and the built-in player.

There is no viewer sign-in and no Telegram login for ordinary users. The shared TeleDrive-derived library is the storage engine behind the Conan content experience. The user browses and plays content as if it were their own library, but the underlying Telegram/TeleDrive identity belongs to the platform owner and is never exposed or shared.

## 2. Central owner account and administration

- There is exactly one central owner identity. Only the owner can initialize/sign in to the central Telegram/TDLib/TeleDrive account and connect the private storage channel.
- Owner setup and credentials are accessible only through a protected owner area in Settings. It must not be shown as an ordinary public login or viewer feature.
- Owner credentials, Telegram login codes, 2FA secrets and TDLib session/database keys stay protected on the owner's trusted device/storage. They are never sent to the bot, staff devices, or ordinary viewers.
- The owner controls all system settings, central account linking, storage channel configuration, bot integration, role assignment, publication policy and the administrator.
- The owner may appoint one administrator/manager.
- The administrator can manage staff membership and approve/invite new staff within delegated permissions. The administrator cannot become owner, sign in as owner, access the owner's Telegram session, change central account credentials, or override owner-only controls.
- Staff members have individual app credentials and roles. They never share the central Telegram account.
- Role capabilities must be enforced by the backend, not merely hidden in the UI. Every membership approval, role change and sensitive action is audited.

## 3. Content and publishing workflow

Supported content:
- Conan episodes and episode qualities.
- Manga volumes/chapters.
- News and posts with text, images and video.
- Movies, specials, OVA and ONA.

Episode workflow:
1. An authorized staff member chooses **Add episode** and selects the Conan series/episode details.
2. The app creates a unique upload request and the bot posts it to the configured private Telegram storage channel.
3. Staff upload one or more video variants as replies to that exact request. Each file is associated with the request's channel ID, message ID and Telegram file metadata.
4. The app lists only the variants actually received. Staff can assign/correct quality labels; one, two or three qualities are all valid. Missing qualities are not fabricated.
5. Staff press **Done**. The bot validates the authorized actor, request, channel, request message and at least one associated file, then records approval. The bot is an approval/workflow gate; it does not act as the media storage engine and does not move video files.
6. Only bot-approved exact message references enter the owner's TeleDrive/TDLib pull queue.
7. The central TeleDrive-derived client pulls the approved files, verifies completion and metadata, and imports/indexes them in the shared library.
8. Content is published to ordinary viewers only after successful pull, verification and publication. Approval alone must never mark media ready or public.
9. Viewers see only available, approved and fully prepared qualities.

News/post workflow:
1. Staff choose **Add news/post**, enter the text/caption and attach image/video media.
2. The bot creates and tracks a request in the private channel.
3. Staff attach the media and press **Done**.
4. The bot validates and approves the exact request and attachments.
5. The shared library/indexing service associates the approved media with the news record; the item becomes public only after required media processing succeeds.

Manga workflow:
- Staff create volume/chapter records and attach approved page/media files through a tracked request.
- The library indexes the content and publishes it after verification.

## 4. TeleDrive-derived shared library behavior

- Integrate and adapt TeleDrive's relevant storage/indexing behavior into our app. The final user interface remains our Conan app, not the stock TeleDrive interface.
- There is one shared central Telegram/TeleDrive identity and one private storage channel configured by the owner.
- All viewers browse the same published library. No per-viewer Telegram account, drive or duplicated upload is required.
- Staff operate the content workflow through app-specific accounts; the bot controls when the central pull client is allowed to fetch files.
- The central identity/session is never distributed to viewers or staff.
- Avoid running a permanent VPS or paid server unless the owner explicitly approves it. Cloudflare may coordinate metadata, staff permissions and bot webhook events, but Cloudflare Workers alone cannot host a persistent TDLib session or act as a long-running Telegram streaming client.
- The implementation must prove how files are delivered to multiple anonymous viewers and how range requests/seeking are supported. Do not claim this is solved merely because the owner device can download a file locally.

## 5. Owner-only Settings area

Settings contains a protected owner entry. It is not an open public sign-up screen.
- Initial owner enrollment must be a one-time secure bootstrap, not an unrestricted registration endpoint.
- After owner bootstrap, no other account can register as owner.
- Owner links the central Telegram/TeleDrive identity and private channel.
- Owner appoints/revokes the administrator and configures the bot.
- Administrator manages staff invitations/approvals, but cannot access owner-only account setup.
- The owner can review audit history and revoke staff/manager access.

## 6. Player and quality selection — exact UX contract

- The viewer opens an episode first. The episode details page is shown before playback.
- **Only video content** can show video-quality choices. Manga pages, text, images, news posts and other non-video items must not show a video-quality selector.
- On the episode details page, show only the qualities that actually exist for that exact episode and are approved, pulled, verified and available for playback. If there is one quality, show that one; if there are two or three, show exactly those available options. Never invent missing qualities.
- The viewer taps one available quality on the episode details page. That selection immediately opens the player with that chosen source.
- **The player has no quality menu, no quality dropdown and no in-player quality switching.** Quality selection is completed before the player is launched.
- Returning from the player returns to the episode details page, where the viewer can choose another available quality.

- Playback should begin as soon as enough data is buffered and continue fetching progressively where the chosen delivery source supports it.
- LibVLC is the broad-format playback engine spike. Compatibility must be tested on real devices; do not claim every format is supported without evidence.
- Player controls include seek, audio/subtitle tracks, subtitle delay, playback speed, resume and screen-on behavior. Low-memory Android performance is a release gate.

## 7. Security, privacy and engineering constraints

- Owner session and credentials never leave owner-controlled secure storage.
- Bot token and webhook secret are stored as Cloudflare Worker secrets, never committed or pasted into chat.
- Staff authentication is separate from Telegram authentication.
- Enforce owner/administrator/editor/moderator permissions server-side.
- Rate-limit authentication and sensitive endpoints; validate inputs; deduplicate Telegram updates; audit sensitive actions.
- Paginate catalog requests (20 items + Load More); avoid N+1 queries and unbounded listeners.
- No paid service, VPS, R2, remote database migration, production deployment or main-branch merge without explicit approval.
- Preserve the old main branch and historical code. Follow SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.

## 8. Known architecture gate — anonymous shared playback

A shared owner account does not automatically make the owner's local Telegram session a public streaming server. A central pull client must fetch approved files, and a delivery mechanism must make them available to anonymous viewers with appropriate access controls, caching, range requests and concurrency handling.

Cloudflare Workers alone cannot maintain a persistent TDLib session or serve as a durable large-file store. Standard Telegram Bot API file download limits also make it unsuitable as the large-file public media origin. The owner has not approved R2, a VPS, or paid infrastructure. Therefore this remains an explicit technical gate: investigate a TeleDrive-compatible shared-library delivery model that respects the no-server/no-unapproved-cost requirement; do not silently substitute individual viewer Telegram logins or claim anonymous streaming works until tested.

## 9. Acceptance tests

- Ordinary viewer can browse episodes, manga, news and specials without login.
- Owner-only bootstrap works once; a second owner registration is rejected.
- Owner can link central Telegram/TeleDrive and private channel.
- Owner can appoint/revoke one administrator.
- Administrator can invite/approve staff but cannot access owner controls.
- Staff cannot read or use owner TDLib session data.
- One, two or three uploaded qualities are indexed accurately; missing qualities stay absent.
- Bot approval is tied to the exact request and channel messages and is idempotent.
- No media becomes public before central pull and verification complete.
- News text, images and videos follow the same approval and publication discipline.
- Anonymous viewer can browse and play via the shared library without Telegram login; test streaming, seeking, interrupted playback, concurrency and large files before release.
- Unauthorized role changes, cross-request attachments, duplicate approvals and unapproved pulls are rejected.


## Existing app feature parity
The native app must restore the existing Conan product scope rather than invent new top-level sections. The preserved section and feature inventory, seed counts, design rules and artwork-provider policy are documented in [CONAN_CONTENT_PARITY_AND_DESIGN.md](CONAN_CONTENT_PARITY_AND_DESIGN.md). The imported seed is limited reference metadata, not a complete archive, and legacy playback URLs are not valid sources for the new player.
