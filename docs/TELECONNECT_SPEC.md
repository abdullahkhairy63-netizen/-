# TeleConnect — Product Specification

Status: approved product direction; implementation is in progress on the feature branch.
Working name: TeleConnect (final name and branding remain changeable).
Target: Android-first media library and streaming app in this repository on `feature/teleconnect-rebuild`.

## Product decision
The former Little Detective website-linked app is retired as a product direction. This repository becomes our own new application, not a continuation of the old episode/link system and not a rebrand of TeleDrive. Existing work and history are preserved; do not publish this rebuild to main.

## Product experience
- Public viewers browse and watch without creating an account or signing in.
- Owner uses an integrated, locally secured Telegram/TDLib client to initialize and manage the private storage drive. Telegram login codes and 2FA secrets must never be collected by the app backend, bot or chat.
- Staff use independent app-specific accounts and server-enforced roles; they do not receive or use the owner's Telegram session.
- Content types: series/episodes/seasons, movies, specials, OVA, ONA, manga/chapters, news, posts and future configurable categories.
- Each media item can have zero or more quality variants; only successfully uploaded and confirmed variants become public.
- Built-in player, download manager, resume, progress persistence and cache management are required.

## VLC-class in-app media player
- Player is a first-class TeleConnect component with its own interface and engine abstraction, not an external-player shortcut.
- Target broad VLC-class compatibility across containers, video/audio codecs, subtitles and network sources. "All formats" is a compatibility goal, not a promise that every codec works on every Android device.
- LibVLC Android 3.7.8 is now the primary compatibility-engine spike because VLC-class broad format support is a core requirement. It is wrapped behind `LibVlcPlaybackController`. Media3/ExoPlayer remains optional for adaptive streaming or Android media-session needs; do not bundle both engines in release until APK size, ABI coverage, licensing and low-memory performance are measured.
- Required capabilities include local files, app downloads, supported HTTPS streams, HLS/DASH, multiple audio tracks, SRT/ASS/SSA and embedded subtitles where supported, subtitle delay/style, speed control, gestures, lock controls, PiP, fullscreen, seeking, resume and offline playback.
- Exact device/codec pass-fail evidence is required before claiming compatibility. Test low-end hardware including Infinix Smart 8 when available.
- Initial embedded player screen and basic controls are in `native/app/src/main/java/com/dictatoreg/teleconnect/player/`. See [player engine decision and acceptance matrix](PLAYER_ENGINE_DECISION.md).

## Public media delivery — unresolved decision
- Viewers must browse and watch without a TeleConnect login.
- Telegram Bot API `getFile` is limited to 20 MB for downloads; the owner's local TDLib session is not a public streaming server.
- The Telegram upload/archive workflow is implemented, but anonymous large-file playback needs a separate public delivery path.
- See [public playback architecture gap](PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md). Do not deploy the bot or claim large-file playback until this decision is approved and tested.

## Channel workflow
1. Staff choose a title, content type, season/episode or chapter identifier and optionally expected qualities in the app.
2. Backend creates a pending upload request and the bot posts its details to the configured Telegram storage channel.
3. Authorized channel staff upload media files in that channel, preferably as replies to the request post.
4. The system associates incoming files with the pending request and records Telegram message identifiers and detected metadata.
5. Staff can assign or correct quality labels. Missing qualities are allowed.
6. An authorized Telegram approver presses the bot's **Done** inline button. The Worker validates the approver ID, exact request/channel/message binding, and the presence of at least one uploaded file, then records an append-only approval.
7. Only approved requests appear in the owner's TDLib pull queue. The bot never downloads or uploads media; the TeleDrive-derived client fetches the exact approved channel messages.
8. Media remains unpublished until the app has imported and verified it; the final confirm/publish endpoint rejects requests without Telegram approval.
9. Public catalog updates only after successful import/publication. Pending or merely uploaded content is never visible to viewers.
10. Support cancellation and replacement of a quality/file with an audit trail.

## Architecture constraints
- Build our own Android application and product experience. TeleDrive is a source of reusable technical components, not the product to ship under a new name.
- The current repository root is Flutter. The approved direction is a native Android Kotlin/Compose application in a separate `native/` area while the existing Flutter tree remains untouched until native builds and core workflows pass.
- TeleDrive upstream is Kotlin Multiplatform/Compose and uses TDLib, Room, WorkManager and Media3. Its current Android build uses Gradle 9.7.0, AGP 9.4.1, Kotlin 2.4.21, Java 21 and compile SDK 37.2; these are upstream values, not a guarantee that every toolchain runner already supports them. Pin a compatible CI toolchain before integration.
- Port only required modules after dependency/license review. Preserve Apache-2.0 notices and mark modified upstream files. Review each transitive/native dependency independently.
- TeleDrive stores files in a private Telegram channel on the signed-in Telegram account. Its local account session is not a server credential.
- Telegram Bot API and owner TDLib are separate identities/APIs. Do not assume Bot API file identifiers are usable as TDLib identifiers. Prove channel upload → update ingestion → TDLib indexing/download → player stream and seek before committing to the production pipeline.
- Bot token is separate from the owner's Telegram session and belongs only in Cloudflare Worker secrets.
- Cloudflare Workers + D1 are the proposed API/workflow layer, subject to free-tier limits and verified architecture. Firebase project `divc` is existing context only; do not assume it is the production backend or modify it without approval.
- No paid dependencies, VPS, Cloudflare R2 or production deployment without explicit approval.

## Security and quality
- Least-privilege roles, owner approval, server-side authorization, rate limits, input validation and audit events.
- Never commit credentials, bot tokens, Telegram API hashes, owner session files or backend secrets.
- Paginate catalog reads (20 items + Load More); avoid N+1 requests and unbounded listeners.
- Preserve the main branch and historical work; work only on the feature branch until review.
- Follow SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.

## Acceptance gates
Test owner onboarding, staff approval, upload request, multiple incoming qualities, missing quality, duplicate quality, cancellation, replacement, publish visibility, viewer playback, seeking, interrupted/resumed downloads, offline cache and unauthorized actions.
Test Bot API/TDLib interoperability before relying on Telegram storage.
Do not claim a feature works until automated or manual evidence is recorded.
