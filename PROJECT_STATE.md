

## TeleConnect rebuild — latest decisions and progress (2026-12-20)

This section supersedes the old Little Detective product scope and legacy episode/manga routing notes above. The older sections remain for historical traceability only.

- [x] Confirmed the product is our own TeleConnect app, not a TeleDrive rebrand or a wrapper around the upstream app.
- [x] Approved a native Android Kotlin/Compose rebuild in a separate `native/` area; keep the existing Flutter source untouched until the native build and feature parity gates pass.
- [x] Audited the existing Cloudflare Worker, D1 migrations, Flutter API callers and CI. See `docs/CLOUDFLARE_BACKEND_AUDIT.md`.
- [x] Audited current TeleDrive upstream build baseline: Gradle 9.7.0, AGP 9.4.1, Kotlin 2.4.21, Java 21, compile SDK 37.2, min SDK 26. These are upstream requirements to validate against CI before importing modules.
- [x] Approved a VLC-class built-in player target. LibVLC is to be compared with Media3 + optional FFmpeg; do not claim universal codec compatibility before device testing. See `docs/PLAYER_ENGINE_DECISION.md`.
- [ ] Create the first native Android app shell and establish a reproducible debug build.
- [ ] Integrate the player engine spike and test real samples/ABI size/performance.
- [ ] Add forward-only D1 migrations for catalog, media variants, upload requests, Telegram updates, publication, playback progress and audit events.
- [ ] Replace the current shared-staff-password workflow with individually revocable staff credentials/invitations and expanded RBAC.
- [ ] Implement Telegram bot webhook and channel request correlation after the owner creates the bot; token must be stored only as a Cloudflare secret.
- [ ] Prove Bot API channel uploads can be indexed and streamed through the owner's TDLib session before selecting the final media pipeline.
- No bot is created or connected yet. Ask the user to create one only when the code and webhook setup are ready; never ask them to paste its token into chat.
- No native APK has been built or tested yet. No Cloudflare deployment, D1 remote migration, Firebase production change, or main-branch update has been performed.


### Native foundation milestone (2026-12-20)
- [x] Added isolated native Android project under `native/` using Kotlin + Jetpack Compose, min SDK 26 and Java 21.
- [x] Added dedicated GitHub Actions workflow `.github/workflows/native-android-ci.yml` to build and upload a debug APK on feature-branch changes.
- [x] Added initial TeleConnect shell screen; this is scaffolding only, not the finished viewer UI.
- [ ] Native CI run #1 is queued for commit `38edad21c17443ba5d5e98dcb2a0511425f58b37`; build result and artifact are not yet verified.
- [ ] Do not ask the user to create the Telegram bot yet. First implement and validate the webhook endpoint, D1 update/idempotency schema, and setup instructions. Then ask the user to create the bot in BotFather and configure the token as a Cloudflare secret (never paste it into chat or commit it).
