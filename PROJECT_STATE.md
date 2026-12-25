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
- Live Edge Functions: staff-access v9, telegram-webhook v6, storage-channel v2, content-workflow v2, owner-password-recovery v2.
- The active feature branch is the source of truth for current Android fixes. content-workflow v2 is deployed to Supabase from this branch; it adds owner/administrator-only catalog listing and archive actions.
- Private Telegram storage channel is registered; bot verification configures the Telegram webhook.
- Two existing chapter requests have approved PDF submissions. Both remain preserved and neither was auto-verified or published.

## Implemented in active feature branch
1. Playback preflight resolves the approved Telegram message, checks file size, and reads an initial byte range before VLC opens. TDLib range downloads are not cancelled when one VLC socket closes. VLC failures surface in the UI; local HTTP is restricted to loopback.
2. Manga PDF workflow adds PDF MIME/extension verification, manga_pdf catalog media, one published PDF reference per chapter, chapter media lookup, and an in-app Android PdfRenderer reader. Existing image-page support remains.
3. Public catalog policies were tightened by removing three older permissive policies; stricter published-parent policies remain.
4. Release discovery scans versioned GitHub releases including prereleases; Gradle versionCode/versionName use APP_VERSION_CODE. Signed prerelease publishing on this feature branch is gated by the existing ALLOW_SIGNED_RELEASE variable. Signing keys were not changed.

5. Telegram message lookup now pages older history using TDLib's documented cursor behavior (from_message_id with offset 0); the previous negative offset walked toward newer messages and could fail to find older approved posts.
6. Staff panel now includes owner/administrator catalog management. Removing a published item archives its catalog entry/item and retires approved media references; it deliberately keeps the original Telegram file in the storage channel.

## Verification
- Previous CI run 406 succeeded. Current CI run 413 (commit 8f0e5425beeb46f954a86246279bcfca606b6468) is in progress for the TDLib history fix and catalog removal UI; do not distribute until both jobs finish.
- Signed prerelease published: detective-conan-build-406, app-universal-release.apk (308,675,199 bytes).
- Supabase confirms manga_pdf check/index/functions are installed and the two existing PDF requests remain approved. Catalog references for episode 2 and chapter 2 point to the registered storage channel and messages 26/28; records were not modified.
- Duplicate permissive catalog policy warnings were resolved. One remaining Auth security warning: leaked-password protection is disabled; this is an Auth configuration setting, not an app compile/runtime failure.
- Real-device playback and PDF acceptance still require testing on the user's phone. Do not claim these passed until confirmed.

## Release boundaries
- Do not modify main or signing keys.
- Do not delete/reset content requests or alter the production Telegram webhook.
- No Cloudflare, paid infrastructure, VPS, or R2.
- Android installation still requires user confirmation; the app can download the signed update internally.
