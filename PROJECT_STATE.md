# Project State — المتحري الصغير | Detective Conan
Updated: 2026-12-25

## Active project
- Android app: native/ (Kotlin + Jetpack Compose).
- Product identity: المتحري الصغير | Detective Conan.
- Active development branch: feature/detective-conan-mega-rebuild.
- Backend: Supabase only. Cloudflare Worker/D1 are retired legacy code and must not be deployed or used.
- Preserve the current visual palette and Conan-focused product identity.

## Live backend
- Supabase project: bowimjcgqkdaxnsbnuca, healthy.
- Applied migrations include:
  - 20261225133759_support_manga_pdf
  - 20261225134035_tighten_public_catalog_policies
  - previous catalog/staff/Telegram workflow migrations through 20261223071000.
- Live Edge Functions: staff-access v9, telegram-webhook v6, storage-channel v2, content-workflow v1, owner-password-recovery v2.
- Deployed staff-access, storage-channel, telegram-webhook, and content-workflow sources match GitHub main; the active feature branch carries the deployed staff-access and webhook setup.
- Private Telegram storage channel is registered; bot verification configures the Telegram webhook.
- Two existing chapter requests have approved PDF submissions. Both remain preserved and neither was auto-verified or published.

## Implemented in active feature branch
1. Playback preflight resolves the approved Telegram message, checks file size, and reads an initial byte range before VLC opens. TDLib range downloads are not cancelled when one VLC socket closes. VLC failures surface in the UI; local HTTP is restricted to loopback.
2. Manga PDF workflow adds PDF MIME/extension verification, manga_pdf catalog media, one published PDF reference per chapter, chapter media lookup, and an in-app Android PdfRenderer reader. Existing image-page support remains.
3. Public catalog policies were tightened by removing three older permissive policies; stricter published-parent policies remain.
4. Release discovery scans versioned GitHub releases including prereleases; Gradle versionCode/versionName use APP_VERSION_CODE. Signed prerelease publishing on this feature branch is gated by the existing ALLOW_SIGNED_RELEASE variable. Signing keys were not changed.

## Verification
- CI run 406 succeeded: Deno Edge Function type-check, Android debug build, signed universal release build, and APK signature verification.
- Signed prerelease published: detective-conan-build-406, app-universal-release.apk (308,675,199 bytes).
- Supabase confirms manga_pdf check/index/functions are installed and the two existing PDF requests remain approved.
- Duplicate permissive catalog policy warnings were resolved. One remaining Auth security warning: leaked-password protection is disabled; this is an Auth configuration setting, not an app compile/runtime failure.
- Real-device playback and PDF acceptance still require testing on the user's phone. Do not claim these passed until confirmed.

## Release boundaries
- Do not modify main or signing keys.
- Do not delete/reset content requests or alter the production Telegram webhook.
- No Cloudflare, paid infrastructure, VPS, or R2.
- Android installation still requires user confirmation; the app can download the signed update internally.
