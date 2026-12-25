# Project State — المتحري الصغير | Detective Conan
Updated: 2026-12-25

## Active project
- Android app: native/ (Kotlin + Jetpack Compose).
- Product identity: المتحري الصغير | Detective Conan.
- Active development branch: feature/detective-conan-mega-rebuild.
- Backend: Supabase only. Cloudflare Worker/D1 are retired legacy code and must not be deployed or used.
- Preserve the current visual palette and Conan-focused product identity.

## Live backend snapshot
- Supabase project: bowimjcgqkdaxnsbnuca, healthy.
- Live Edge Functions: staff-access v9, telegram-webhook v6, storage-channel v2, content-workflow v1, owner-password-recovery v2.
- The deployed staff-access, storage-channel, telegram-webhook, and content-workflow function sources were compared with GitHub main; they match exactly. The feature branch now carries the deployed staff-access and webhook-setup source.
- The private Telegram storage channel is registered. Bot verification configures the Telegram webhook.
- Two existing chapter requests contain approved PDF submissions (same file name and Telegram file unique ID); preserve both. Do not auto-verify or publish them.

## Implemented in the active feature branch (not yet CI-verified)
1. Playback preflight resolves the approved Telegram message, checks size and reads an initial byte range before VLC opens. TDLib range downloads are no longer cancelled when an individual VLC socket closes. VLC errors are surfaced to the UI, and local HTTP is restricted to loopback.
2. Manga PDF support adds a manga_pdf catalog media type, PDF MIME/extension recognition in verification, one published PDF reference per chapter, chapter media lookup, and an in-app Android PdfRenderer reader. Existing image-page support remains.
3. Release discovery now scans versioned GitHub releases including prereleases; Gradle versionCode/versionName are tied to APP_VERSION_CODE. Android still requires user confirmation to install a downloaded APK update.
4. Feature branch source is synchronized with deployed staff-access and storage-channel implementations.

## Pending verification and deployment
- Migration source: supabase/migrations/20261225143000_support_manga_pdf.sql; it must be applied to the live Supabase project and then checked.
- Run Deno type checks and native Android CI; inspect any failed compile or function checks before continuing.
- The feature branch workflow creates a debug APK; signed release publishing remains gated to main and the existing ALLOW_SIGNED_RELEASE variable.
- Real-device playback and PDF acceptance still require testing on the user's phone. Do not claim either passed until confirmed.

## Boundaries
- Do not modify main or signing keys.
- Do not delete/reset user content requests or alter the production Telegram webhook.
- No Cloudflare, paid infrastructure, VPS, or R2.
- Do not call the app fixed until CI and real-device acceptance tests pass.
