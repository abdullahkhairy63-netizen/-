# TeleDrive Integration Assessment

Reviewed on 2026-12-20 against the public `Mahmud0808/TeleDrive` repository (default branch `master`).

## Verified facts
- TeleDrive is a Kotlin / Compose Multiplatform application with Android, desktop, shared storage, and UI modules.
- Its Android module depends on the `:shared` and `:ui` modules, TDLib, AndroidX Media3 ExoPlayer (including HLS and datasource components), Room, WorkManager, and Compose.
- Android minimum SDK is 26. This includes Android 13 devices.
- The repository declares Apache License 2.0. Any copied or modified source must retain required copyright/license notices and mark modified files. Review third-party dependency licenses separately.
- TeleDrive describes itself as a client-side app with no TeleDrive-hosted account/server. It signs into Telegram using the user's Telegram account and stores a local drive index. It supports private-channel storage and video/audio streaming through Telegram.
- The current target repository is a Flutter app. TeleDrive is not a Flutter package and cannot be added as a normal Flutter dependency.

## Integration recommendation
Prefer a native Android/Kotlin Compose rebuild in this repository, using TeleDrive's Android/shared modules as the storage foundation, rather than attempting to embed the full Compose application inside Flutter. This avoids a fragile UI-in-UI bridge and allows direct use of TDLib, Media3, Room, and WorkManager. Keep Cloudflare Worker/D1 as a separate backend service for staff accounts, upload requests, publication metadata, and Bot API orchestration.

This is a recommendation, not yet a completed port. Before copying source, inventory all TeleDrive modules, assets, native libraries, Gradle plugin requirements, and third-party notices. Preserve the upstream attribution and Apache-2.0 license.

## Critical identity and workflow separation
- Owner Telegram sign-in is a client-side TDLib session used by the TeleDrive-derived storage client. It is not a password or login token that should be sent to Cloudflare.
- The channel bot has its own Bot API token, stored only as a Cloudflare secret. It must be an administrator in the selected channel with the minimum required permissions.
- Staff authenticate to the app backend with app-specific accounts. Staff must never share the owner's Telegram session or Telegram login code.
- The bot and the owner's TDLib client are separate Telegram identities/APIs. Verify that files posted by staff/bot in the channel become visible to the owner's TDLib client and can be indexed/played. Do not assume Bot API file IDs can be used as TDLib file IDs.
- Verify channel update delivery, association of replies to pending requests, file-size handling, download/stream behavior, seeking, and media range behavior with actual test files before finalizing the backend design.

## Main technical risks
1. Flutter-to-Kotlin migration: current app features and Cloudflare client need an explicit migration inventory so no approved functionality is silently lost.
2. TDLib native binaries and app size: measure ABI-specific APK size and startup/memory on a modest Android phone.
3. Telegram API limits and file identifiers: Bot API and TDLib have different models and limits; prove the upload-to-index path end-to-end.
4. Media compatibility: test common MP4/H.264/AAC, HEVC, MKV, subtitles, HLS, encrypted files, seeking, and low-bandwidth interruptions. Optional FFmpeg decoder increases app size and is not assumed by default.
5. Build toolchain: upstream currently targets a recent Android/Kotlin/Gradle toolchain. Check GitHub Actions compatibility and pin a reproducible supported toolchain before integration.
6. Licensing: preserve TeleDrive Apache-2.0 notices and separately audit TDLib, Media3, and every bundled/native dependency before redistribution.

## Next implementation sequence
1. Inventory the current Flutter app, Worker/D1 code, tests, and CI to create a keep/port/retire matrix.
2. Inventory upstream TeleDrive modules and platform-only dependencies.
3. Establish the Android/Kotlin build in a separate feature branch and verify a clean debug APK.
4. Port the minimum TeleDrive Android/shared/UI modules with attribution.
5. Add the new media catalog/player experience.
6. Add Cloudflare staff and publication API plus the Telegram Bot API channel workflow.
7. Run end-to-end upload → confirm → publish → viewer playback/download tests.

No backend has been deployed, no bot token or owner Telegram session has been configured, and no APK has been built by this assessment.


## Architecture correction — direct viewer sessions (2026-12-20)

The former owner-origin relay proposal is superseded. The storage channel remains private; each viewer signs into Telegram locally, joins the channel once, and reads the selected Telegram message through their own TDLib session. The owner phone is not a media origin. The app's loopback byte-range bridge serves only LibVLC on 127.0.0.1. Cloudflare returns approved chat/message coordinates and never proxies media bytes. Telegram credentials and TDLib session data remain local to each viewer device. See docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md for implementation and acceptance tests.
