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
- Migrations applied: catalog/staff/Telegram workflow through 20261223071000, support_manga_pdf (20261225143000), and tighten_public_catalog_policies (20261225144500).
- Live Edge Functions: staff-access v9, telegram-webhook v6, storage-channel v2, content-workflow v1, owner-password-recovery v2.
- Live staff-access, storage-channel, telegram-webhook, and content-workflow sources match the deployed versions. Feature branch now carries the deployed staff-access and webhook-setup source.
- Private Telegram storage channel is registered; bot verification configures the Telegram webhook.
- Two existing chapter requests have approved PDF submissions. Both are preserved and neither was auto-verified or published.

## Implemented in active feature branch
1. Playback preflight resolves the approved Telegram message, checks file size, and reads an initial byte range before VLC opens. TDLib range downloads are not cancelled when one VLC socket closes. VLC failures now surface in the UI; local HTTP is restricted to loopback.
2. Manga PDF workflow: PDF MIME/extension verification, manga_pdf catalog media, one published PDF reference per chapter, chapter media lookup, and an in-app Android PdfRenderer reader. Existing image-page support remains.
3. Public catalog policies were tightened by removing three older permissive policies; the stricter published-parent policies remain.
4. Release discovery scans versioned GitHub releases including prereleases; Gradle versionCode/versionName use APP_VERSION_CODE. Signed prerelease publishing is enabled on this feature branch only when the existing ALLOW_SIGNED_RELEASE variable is true. Signing keys were not changed.

## Verification
- Latest successful CI run before release-gate change: run 405; Deno Edge Function type-check and Android debug APK build both succeeded. Debug artifact upload was in progress at last check.
- Supabase migration verification confirmed the manga_pdf constraint/index/functions are present and both existing PDF requests remain approved.
- Supabase performance warnings for duplicate permissive catalog policies were resolved. One remaining Auth security warning: leaked-password protection is disabled; this is an Auth configuration setting, not an app compile/runtime error.
- Real-device playback and PDF acceptance still require the user's phone test. Do not claim these passed until confirmed.

## Release boundaries
- Do not modify main or signing keys.
- Do not delete/reset content requests or alter the production Telegram webhook.
- No Cloudflare, paid infrastructure, VPS, or R2.
- Android installation still requires user confirmation; no silent APK installation.
