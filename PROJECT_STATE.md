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
- Live Edge Functions: staff-access v9, telegram-webhook v6, storage-channel v3, content-workflow v3, owner-password-recovery v2. All five are currently configured with verify_jwt=false; staff/content functions still validate the user access token inside the function.
- The active feature branch is the source of truth for current Android fixes. content-workflow v3 is deployed to Supabase from this branch; it adds owner/administrator-only catalog listing and archive actions.
- Private Telegram storage channel is registered; bot verification configures the Telegram webhook.
- Two existing chapter requests have approved PDF submissions. Both remain preserved and neither was auto-verified or published.

## Implemented in active feature branch
1. Playback preflight resolves the approved Telegram message, checks file size, and reads an initial byte range before VLC opens. TDLib range downloads are not cancelled when one VLC socket closes. VLC failures surface in the UI; local HTTP is restricted to loopback.
2. Manga PDF workflow adds PDF MIME/extension verification, manga_pdf catalog media, one published PDF reference per chapter, chapter media lookup, and an in-app Android PdfRenderer reader. Existing image-page support remains.
3. Public catalog policies were tightened by removing three older permissive policies; stricter published-parent policies remain.
4. Release discovery scans versioned GitHub releases including prereleases; Gradle versionCode/versionName use APP_VERSION_CODE. Signed prerelease publishing on this feature branch is gated by the existing ALLOW_SIGNED_RELEASE variable. Signing keys were not changed.

5. Telegram message lookup now pages older history using TDLib's documented cursor behavior (from_message_id with offset 0); the previous negative offset walked toward newer messages and could fail to find older approved posts.
6. Staff panel includes owner/administrator catalog management. Removing a published item archives its catalog entry/item and retires approved media references; it deliberately keeps the original Telegram file in the storage channel.
7. Staff content panel was refreshed: clearer episode/chapter selector, improved button hierarchy, visible action/error banner, progress indicator, explicit delete-content label, and independent loading of requests/team/catalog so one failed list no longer hides the delete section.
8. Staff API recognizes Supabase asymmetric-JWT gateway errors and reports expired/invalid sessions clearly; repeated actions are disabled while an action is running.
9. Telegram message lookup now reports whether TDLib sees an empty channel history or a populated history that lacks the requested message, including the channel title and scanned message-ID range.
10. Video and manga now establish storage-channel access before resolving any approved Telegram message. The app fetches both the registered channel ID and invite from Supabase, joins using the saved TDLib account, tolerates an already-member response only after verifying the expected chat is reachable and its history can be read, and rejects invite/catalog channel mismatches.
7. Staff content panel was refreshed: clearer episode/chapter selector, improved button hierarchy, visible action/error banner, progress indicator, explicit delete-content label, and independent loading of requests/team/catalog so one failed list no longer hides the delete section.
8. Staff API now recognizes Supabase asymmetric-JWT gateway errors and reports expired/invalid sessions clearly; repeated actions are disabled while an action is running.

## Verification
- CI run 414 succeeded for commit 92131c1a6fedf77eb274c530c12f8e406cd8a5eb. Latest staff UI commits include 6dc231b623874e6018439ffcd9ad6a4c153b43af (CI run 424 succeeded). Telegram lookup/manga recovery commits: ccb6aa7ef80e9c8443f86c5e0469563cb5be663a and d71ffa897d39e5470eae0e13a63e60f46726e093; CI run 426 debug APK and Supabase function type-check succeeded; its signed release job was still building at last check. Storage-access preflight changes and the matching `storage-channel` function source are committed; Supabase `storage-channel` v3 now returns the registered `chat_id` with its invite metadata. Latest CI run 431: Supabase Edge Function type-check passed; debug and signed release APK builds are in progress. No new artifact is available yet.
- Signed prerelease published: detective-conan-build-406, app-universal-release.apk (308,675,199 bytes).
- Supabase confirms manga_pdf check/index/functions are installed and the two existing PDF requests remain approved. Catalog references for episode 2 and chapter 2 point to the registered storage channel and messages 26/28; records were not modified.
- Duplicate permissive catalog policy warnings were resolved. One remaining Auth security warning: leaked-password protection is disabled; this is an Auth configuration setting, not an app compile/runtime failure.
- Real-device playback and PDF acceptance still require testing on the user's phone. Do not claim these passed until confirmed.

## Release boundaries
- Do not modify main or signing keys.
- Do not delete/reset content requests or alter the production Telegram webhook.
- No Cloudflare, paid infrastructure, VPS, or R2.
- Android installation still requires user confirmation; the app can download the signed update internally.
