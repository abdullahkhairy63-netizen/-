# TeleConnect — Product Specification

Status: approved product direction; implementation has not yet begun.
Working name: TeleConnect (final name and branding remain changeable).
Target: Android-first media streaming and library app, developed in this repository on `feature/teleconnect-rebuild`.

## Product decision
The former Little Detective website-linked app is being retired as a product direction. This repository becomes a new application, not a continuation of the old episode/link system. Existing work is retained in Git history and the main branch; do not delete it or publish this rebuild to main.

## Product experience
- Public viewers: browse and watch without creating an account or signing in.
- Owner: signs into the integrated TeleDrive-derived client using the owner's own Telegram account to initialize and manage the private storage drive. Telegram login codes and 2FA secrets must never be collected by the app's backend or bot.
- Staff: use app-specific staff accounts and server-enforced roles; they do not receive or use the owner's Telegram session.
- Content types: series/episodes, seasons, movies, specials, OVA, ONA, manga/chapters, news, posts, and future configurable categories.
- Each media item can have zero or more quality variants; only successfully uploaded and confirmed variants become public.
- Built-in playback, download manager, resume, progress persistence, and cache management are required. Streaming must be verified against real supported Telegram media sources; do not promise playback for unsupported formats or inaccessible files.

## Channel workflow
1. Staff choose a title, content type, season/episode or chapter identifier, and optionally expected qualities in the app.
2. Backend creates a pending upload request and the bot posts its details to the configured Telegram storage channel.
3. Authorized channel staff upload the relevant media files in that channel, preferably as replies to the request post.
4. The system associates incoming files with the pending request and records Telegram file/message identifiers and detected metadata.
5. Staff can assign or correct quality labels. Missing qualities are allowed.
6. Staff press Confirm/Done. The backend validates that at least one usable file is attached, prevents duplicate quality entries, and publishes only confirmed variants.
7. The public catalog updates automatically. Draft/pending content is never visible to viewers.
8. Support cancellation and replacement of a quality/file with an audit trail.

## Architecture constraints
- Reuse or port suitable TeleDrive components only after source-level compatibility review.
- TeleDrive is a Kotlin Multiplatform/Compose project using TDLib; the current target app is Flutter. This is a cross-stack integration decision, not a drop-in Flutter dependency. Evaluate either a native Android/Kotlin app migration or a maintained Android bridge/module before implementation.
- TeleDrive stores files in a private Telegram channel on the signed-in Telegram account. Its local account session is not automatically a server credential.
- The Telegram bot uses a separate bot token and Bot API updates. Never expose bot tokens, Telegram API hashes, owner session files, or backend secrets in the client or repository.
- Cloudflare Workers + D1 are the proposed API/workflow layer, subject to free-tier limits and a verified architecture. Firebase project `divc` is existing context only; do not assume it is the chosen production backend or modify it without approval.
- Bot API file access/streaming limits, channel update delivery, file size handling, file identifiers, and playback/HTTP range behavior must be tested before selecting the final storage/streaming path.
- Use least-privilege roles, owner approval, server-side authorization, rate limits, input validation, and audit events.
- No paid dependencies, VPS, or Cloudflare R2 without explicit approval.

## Engineering and acceptance gates
- Follow SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.
- Preserve main branch and all historical work; work only on the feature branch until review.
- Keep Android performance suitable for modest devices; paginate catalog reads (20 items + Load More), avoid N+1 requests and unbounded listeners.
- Never commit credentials or secrets.
- Test: owner onboarding, staff approval, upload request, multiple incoming qualities, missing quality, duplicate quality, cancellation, replacement, publish visibility, viewer playback, seeking, interrupted/resumed downloads, offline cache, and unauthorized actions.
- Do not claim a feature works until automated or manual evidence is recorded.
