# Project State — المتحري الصغير | Detective Conan

## 2027-01-02 — Admin UX simplification
- Reorganized the native Staff Management screen into focused text-labelled panels: upload content, review requests, published catalog, team, owner storage settings, and design preview. Removed icon-only admin navigation and added restrained content-size transitions.
- Upload panel now offers numbered episode/chapter requests, standalone news/movie/special/OVA requests, and an owner/administrator character form backed by the existing `character_profiles` table.
- Published-content panel now includes published characters and pages through all published episode/chapter/catalog rows in bounded 1,000-row batches; archive still preserves Telegram originals and retires approved media references.
- Content review list filters to active states so published/cancelled/rejected requests do not accumulate in the admin queue. Successful publish/cancel now asks the trusted Edge Function to delete the corresponding Telegram request prompt; the UI reports if Telegram deletion could not be confirmed.
- Viewer home navigation no longer surfaces Events, Posts or Trivia/Competitions as top-level tiles. Search remains accessible from the top bar and was removed from bottom navigation.
- Added a cover-design preview panel (title, subtitle and artwork URL preview; copyable design brief). Exporting a final image file is not implemented yet and is intentionally not presented as complete.
- Added migration `202701020001_request_prompt_cleanup.sql` for a service-role-only RPC that returns the Telegram request prompt identifiers to the Edge Function. This migration and Edge Function source are staged on the isolated fix branch only; production Supabase has not been changed or deployed.
- No release APK has been published for this UX pass. CI/build and Edge Function type-check are pending.
- Dictator Tools guidance used: dictator-tools, dictator-project-workflow, DUCS Design Director, DUCS Mobile Engineer, DUCS Motion Animation Engineer, and Dictator Accessibility/RTL. The Dictator Tools reference repository remains read-only.

Updated: 2026-12-26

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
- CI run 431 succeeded for commit `ab1fdae1bcdc7a534ab9d9fe175baba0eaa29407` (run URL: https://github.com/abdullahkhairy63-netizen/-/actions/runs/51865241213). Both `debug-apk` and `release-apk` jobs passed, including Supabase Edge Function type-check, debug APK build/upload, signed universal release build, APK signature verification, artifact upload, and GitHub Release publishing.
- Signed prerelease `detective-conan-build-431` published. Direct APK: https://github.com/abdullahkhairy63-netizen/-/releases/download/detective-conan-build-431/app-universal-release.apk (308,675,199 bytes; SHA-256 `59f21653636e5ad4eb9e5d88807d610ac5f10f1d5bd23abc1d864e673644a36b`). Workflow artifacts are also available until 2027-03-25.
- Supabase confirms `storage-channel` is ACTIVE at v3 and its deployed source returns the registered `chat_id`, `channel_title`, and invite metadata. The Android preflight and backend response contract are therefore aligned.
- Supabase confirms manga_pdf check/index/functions are installed and the two existing PDF requests remain approved. Catalog references for episode 2 and chapter 2 point to the registered storage channel and messages 26/28; records were not modified.
- Duplicate permissive catalog policy warnings were resolved. One remaining Auth security warning: leaked-password protection is disabled; this is an Auth configuration setting, not an app compile/runtime failure.
- The APK was built from commit `ab1fdae...`; branch HEAD is `87ed582d647939442e8cfd565cf2096368bc80f2`, which only adds project-state verification notes after the tested app-source commit. Real-device playback and PDF acceptance still require testing on the user's phone. Do not claim these passed until confirmed.

## Release boundaries
- Do not modify main or signing keys.
- Do not delete/reset content requests or alter the production Telegram webhook.
- No Cloudflare, paid infrastructure, VPS, or R2.
- Android installation still requires user confirmation; the app can download the signed update internally.

## 2026-12-26 — Telegram-style news media

- Added a migration for ordered news attachments in `catalog_media`: media metadata, album group ID, and Telegram message ordering. Existing `manga_pdf` rows remain valid.
- Added a database trigger that attaches every verified non-text Telegram submission to its news item when the item is published; captions are retained per message.
- Updated the Telegram webhook parser to retain album IDs, message ordering, photo/video/animation/audio/document metadata, and video-note classification.
- Deployed `telegram-webhook` version 7 to Supabase project `bowimjcgqkdaxnsbnuca`.
- Added ordered Telegram news media loading to the Android public catalog client and news item model.
- Added news feed previews and in-app news detail rendering: photos download through the signed-in TDLib session; videos/animations open in the in-app player; per-message captions are displayed.
- Added TDLib support for Telegram video notes.
- Live Supabase schema and trigger were applied and verified. Android CI is running for commit `e74773b0cfebaf09bb45cffaeb6deb563db849ac`; APK delivery is pending CI completion.
## 2026-12-26 — TeleDrive-style Telegram playback restoration

- Restored direct in-app video streaming through a loopback-only HTTP byte-range server backed by TDLib `DownloadFile`/`ReadFilePart`; playback requests bounded byte windows instead of downloading the entire media file first.
- LibVLC remains the primary in-app player. If LibVLC reports an error or playback has not started after 30 seconds, the UI offers an explicit opt-in to download the file and open it with an installed external player.
- Video classification uses Telegram MIME metadata first and common video filename extensions as a fallback. Non-video attachments are rejected by the video player instead of being mislabeled as MP4.
- External fallback shares only the TDLib-downloaded file through AndroidX FileProvider. Its configured path matches TDLib's `filesDirectory` under `files/telegram-user-tdlib/files/`.
- The direct-streaming implementation has passed CI build run 450 (`f20d396...`). Follow-up commits add MIME/extension classification, startup timeout, duplicate message-lookup removal, and MIME preservation for external fallback; latest source commit is `5a48b9aef5cd427415e60f072b59c06bce5e22a4`.
- Important acceptance boundary: CI compilation/signature checks are not proof of successful playback on a physical device. Real-device testing against an actual approved Telegram video and a non-video attachment is still required before calling this fixed or asking the user to install the update.


## 2026-12-26 — Playback CI syntax correction

- Fixed the malformed boundary between the playback-start `LaunchedEffect` and the 30-second startup-timeout `LaunchedEffect` in `PlayerActivity.kt`; they are now separate Compose effects.
- Root cause confirmed from Android CI run 453 logs: Kotlin reported a syntax error at line 291 and consequently treated the timeout effect's `delay` as outside a coroutine. The Compose `LaunchedEffect` import was already present.
- Source fix committed as `cfe906192619d08ef94b6b3d3b13a92964582f2d`. New CI run must pass before producing or sharing an APK. Physical-device streaming acceptance remains outstanding.


## 2026-12-26 — Direct TDLib / Media3 playback integration (in progress)
- Replaced the local HTTP + LibVLC playback handoff in the Android episode player with a direct Media3 DataSource backed by the app's TDLib MediaByteSource, following TeleDrive's architecture: ExoPlayer requests byte ranges through Media3ByteSourceDataSource; no full-file download is required before playback.
- The app now resolves the approved Telegram media once, keeps the bounded byte source alive for the playback session, probes the initial bytes, and uses the same resolved media for the explicit external-download fallback.
- Source-level change only until CI passes. The catalog Telegram chat_id/message_id must still identify an existing post; a missing reference such as the one shown in the user's recording cannot be repaired by changing the player engine. Physical-device playback acceptance remains outstanding.

## Playback repair — 2026-12-27
- Replaced the previous VLC/local-HTTP playback route with Media3 ExoPlayer backed by TDLib random-access byte reads; the change is in commit e7e1e12242ecac9f0bdf8ea9195be37f445e6cab and its CI run 457 passed both debug and signed-release APK jobs.
- Follow-up repair passes alternate approved quality message references to PlayerActivity. If the selected Telegram message is unavailable, the player tries sibling qualities for the same catalog item, preferring a lower resolution before a higher one, and tells the viewer when it had to switch.
- MediaItem now carries an explicit video MIME type so Media3 can choose the progressive extractor for the app's custom teledrive:// URI.
- These changes are compile/build validated only. Actual playback, seeking, and download still require a real-device test against the configured private Telegram channel.
- Live catalog inspection found episode 1 approved media rows pointing to Telegram message IDs 44 (360p) and 45 (1080p), both in storage chat -1005871162289. The reported missing message 44 is therefore a stale/unavailable Telegram reference, not a missing catalog row; the 1080p sibling is available in the catalog as a fallback candidate, but Telegram availability must be confirmed by the signed-in viewer session.


## Playback repair verification — 2026-12-27 (CI run 460)
- Fixed the TDLib history-page cursor offset in commit `c05fb7bba83e04d253f38b6249dbfcf514e81432`: after the newest page, the next request uses offset `-1` from the last page's oldest message ID to move strictly toward older messages.
- CI run 460 completed successfully for this exact commit. Both `debug-apk` and `release-apk` jobs passed; the signed release APK signature was verified and both APK artifacts were uploaded.
- This confirms build and signing only. It does not prove that Telegram message 44/45 is accessible to the user's account or that playback/seek works on the physical phone.
- Downloading a video remains a separate explicit action outside the player; no download control was added to the player UI. The exact download destination/placement is still to be finalized before implementing its UI.


## Telegram streaming and message lookup — 2026-12-27

- Upstream source review corrected an earlier assumption: TeleDrive's Android playback uses a Media3 DataSource backed by a buffered Telegram byte source; the desktop LocalStreamServer is not the Android playback path. Our Media3 adapter is structurally similar, so it was not accurate to identify the adapter itself as the root cause.
- Updated `TelegramUserSession.openApprovedMediaByteSource` to follow TeleDrive's Android TDLib range-read sequence more closely: try `ReadFilePart` from the local cache first; when unavailable, request `DownloadFile(fileId, priority, offset, 0, false)`; poll `GetFile` until the local downloaded prefix covers the requested range; then read and validate the exact byte count. The old `GetFileDownloadedPrefixSize` polling path was removed.
- Updated uncached Telegram message resolution to use `SearchChatMessages` with an empty query and a zero initial cursor, following TeleDrive's server-backed message search pattern. This removes the initial `GetChatHistory(from_message_id=0, offset=-1)` request that could be rejected by TDLib on a fresh session.
- Updated numbered episodes/chapters navigation: the list now displays one 20-entry page at a time and includes a numeric jump field, so the user can open the page containing episode 1225 or a chosen manga chapter without manually loading every preceding page.
- Source commits: `9de38f52aa77f4a26d4f61898ff294a5c36dc0bf` (stream read), `9b2c882b473581e53fd25f11dc2ea9a14099e369` (message lookup), `cba001d832b29a34da5dde343a6c98aa6f6b2449` and `348980f2b365b9674cb696e87151d9e7902356ca` (number navigation).
- Current CI run 466 is building the combined branch head `348980f2b365b9674cb696e87151d9e7902356ca`; debug/release result pending at time of this note.
- CI validates compilation and signing only. No claim of successful physical-device playback, seeking, or downloading is made until the user tests the built APK against the actual storage channel and account.

## 2027-01-01 — TeleDrive-style playback and clean catalog reset

- Active source of truth remains `feature/detective-conan-mega-rebuild`; latest implementation commit: `3162b4bb09c33f90caf0f9b4f58e591e83568553`.
- Added a loopback HTTP byte-range server adapted from Mahmud0808/TeleDrive under Apache-2.0. The external-player fallback now streams ranges from the viewer's TDLib session to VLC/AST Player instead of downloading the entire video first. Upstream license is preserved in `third_party/TELEDRIVE-LICENSE-APACHE-2.0.txt`.
- Fixed a Telegram TDLib range-coverage bug: reads now request more bytes when the requested range extends beyond the current downloaded prefix; the read wait window is 90 seconds. Search pagination excludes the previous cursor to avoid repeating the same message page.
- Telegram webhook quality metadata now prefers actual video height over captions/filenames.
- `content-workflow` checks Telegram `getWebhookInfo` and repairs the webhook before creating a new upload request, preserving pending updates. Live Supabase Edge Function versions: `telegram-webhook` v9 and `content-workflow` v4.
- Fresh catalog reset: all previously published numbered entries were archived, standalone published news items were archived, and approved media references were retired. The structural roots `conan-episodes` and `conan-manga` remain published. Telegram channel files and historical request/submission records were not deleted.
- GitHub Actions run #487 for commit `3162b4bb09c33f90caf0f9b4f58e591e83568553` is the validation/release gate. Do not claim physical-device playback until VLC/AST and in-app playback are tested on a real Android device.


## 2027-01-01 — media pipeline diagnosis and repair branch

- Created isolated branch `fix/detective-conan-media-pipeline` from `feature/detective-conan-mega-rebuild`; no changes were made to the development branch or main.
- Read-only production snapshot: the Conan series item is published; episode 1 is the only published episode entry and has two approved video references in storage channel `-1005871162289` (Bot API message IDs 62 and 63). Episode 2 and episode 1225 are archived. The manga item is published, but both chapter entries are archived and all five PDF media references are retired; there are zero approved PDFs and zero published manga chapters. No production rows were modified.
- Confirmed the live Telegram webhook stores Bot API `message_id` values directly in `catalog_media.telegram_message_id`. The Android resolver previously passed these values unchanged to TDLib. TDLib channel message identifiers use the Bot API message number multiplied by 1,048,576; for the two active episode references, the TDLib identifiers are 65,011,712 and 66,060,288.
- Replaced the resolver's message-ID handling and changed history search to use TDLib's returned `next_from_message_id` cursor with offset 0. Added regression tests for conversion and cursor progression.
- Confirmed the former streaming path requested `DownloadFile(..., limit=0)`, which means an unlimited download from the requested offset. The resolver now requests bounded 1 MiB windows; the byte cache is aligned to that window. Added tests for the bounded window and HTTP 206/416 behavior.
- Hardened Media3 and local HTTP streaming against premature empty reads; fixed player foreground-resume state handling.
- Added an image-page manga reader with Telegram download, image validation, stable Telegram-message ordering, previous/next navigation, pinch zoom and pan. The existing PDF reader remains, with a 30-minute download timeout.
- The catalog client now only exposes approved `video` media as playback qualities. Manga image pages remain separate from PDF assets.
- GitHub Actions run 492 for commit `507a3d3d8ddccf6a39736b0f3de4893d6e8f1e98` passed: Supabase Edge Function type-check, `:app:testDebugUnitTest`, and `:app:assembleDebug`; debug artifact uploaded. This is build/unit-test evidence only, not physical-device playback verification.
- No production database migration or update was executed. No Telegram channel/message, owner/staff record, signing key, release credential, or unrelated branch was modified.
- Remaining acceptance tests: actual TDLib retrieval with the signed-in owner/viewer account, Media3 video/audio synchronization and seek on device, VLC/AST playback, a real PDF, and a real manga image chapter. Do not claim these passed until tested on a physical device.

- Final CI run 493 for the completed repair commit `8ac1425cfbfee8489fafddb848f7bd216370066c` passed: Supabase Edge Function type-check, `:app:testDebugUnitTest`, and `:app:assembleDebug`. The debug artifact is `teleconnect-native-debug.zip` (artifact ID 18414361635): https://github.com/abdullahkhairy63-netizen/-/actions/runs/53170168723/artifacts/18414361635. The signed release job was intentionally skipped on the isolated fix branch; no release APK was generated because physical-device acceptance remains outstanding.
