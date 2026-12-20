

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


### TeleConnect implementation progress — 2026-12-20 (continued)

- [x] Added the official Android LibVLC 3.7.8 dependency and a first embedded player screen/controller with playback and seek controls. The player engine remains behind an adapter for future engine choices.
- [x] Added D1 migrations 0003 and 0004 for catalog items, seasons/episodes/chapters, upload requests, media variants, Telegram update replay protection, audit events, anonymous watch progress and media file metadata.
- [x] Added public catalog paging (20 items), item detail, staff catalog creation, entry creation, upload request listing/detail, quality correction, confirmation, cancellation and replacement routes.
- [x] Added Telegram channel request posting, webhook secret validation, update de-duplication/retry, channel allowlisting, reply-to-request matching and media metadata ingestion.
- [x] Replaced new staff requests with individual applicant-chosen passwords; owner approval creates an individual login. Legacy shared-password rows remain compatible.
- [x] Added secure bot setup instructions in `docs/TELEGRAM_BOT_SETUP.md`. Bot creation is still not needed until the Worker is reviewed and intentionally deployed.
- [x] Worker syntax and D1 schema CI passed after the catalog, Telegram and media metadata additions.
- [ ] Native APK CI is testing the Android 37.2 toolchain and LibVLC integration. Previous CI failures were diagnosed as SDK setup/API-level mismatches; the current run must finish successfully before claiming a working APK.
- [ ] Add media audio/subtitle track selection, speed controls, PiP, lock/gesture UI, and persisted watch progress.
- [ ] Implement the native TDLib owner session and prove channel media indexing/streaming against the bot-upload path.
- [ ] Build the staff app UI and connect it to the Worker API.
- No bot has been created or configured, no Worker/D1 remote deployment has occurred, and `main` remains untouched.


### Native build result and packaging adjustment (2026-12-20)
- [x] First native debug APK build succeeded on GitHub Actions run `50584471187` (commit `75bc56561b51136ae0468de0397d7e3426709ab8`). The uploaded universal artifact archive was 106.6 MB, confirming the need to avoid shipping all VLC native ABIs in one APK.
- [x] Added ABI-specific APK splits for `arm64-v8a` and `armeabi-v7a`; the next native CI run validates the split outputs.
- [ ] Inspect the individual APK sizes and confirm the arm64 package is the correct choice for the user's device before sharing a test APK.
- [ ] Add audio/subtitle track menus, playback speed, PiP, lock/gesture controls and persisted resume.
- The successful build proves the Kotlin/Compose shell and initial LibVLC player compile; it does not yet prove playback of every codec or Telegram storage streaming.


### Public playback delivery gate (2026-12-20)
- [x] Verified the current Telegram Bot API documentation: standard `getFile` downloads are limited to 20 MB; unlimited downloads require a self-hosted Local Bot API Server.
- [x] Documented the architecture gap: the owner's local TDLib session is not a public streaming origin for anonymous viewers.
- [x] Recommended path if viewer login must remain absent: Telegram as private upload/archive + R2 as a public delivery mirror, with a strict 10 GB free-tier cap and hard stop before any billable overage.
- [ ] User approval is required before adding R2 bindings, credentials, storage migrations or any paid-overage-capable configuration.
- [ ] Until the delivery path is approved, do not ask the user to create the Telegram bot or claim large-file anonymous playback is solved.


### Telegram approval gate milestone (2026-12-20)
- [x] Bot request messages now include a **Done / approve** inline button.
- [x] Webhook accepts `callback_query` updates and checks the approver's numeric Telegram ID against `TELEGRAM_APPROVER_IDS`.
- [x] Approval is bound to the exact request ID, storage channel ID and original request message ID; approval is rejected until at least one reply-file has been indexed.
- [x] Approval records are stored separately from media readiness/publication and protected by append-only SQLite triggers.
- [x] Owner-only `GET /v1/admin/telegram/approved-requests` returns approved request rows plus pending Telegram message references/quality metadata for the TDLib pull client.
- [x] Staff-side confirm/publish endpoint now refuses to publish unless a Telegram approval exists.
- [x] Added `cloudflare/worker/.dev.vars.example` and ignored the real local `.dev.vars`; bot token and webhook secret must still be Cloudflare Worker Secrets in production.
- [x] Worker CI migration validation now checks the approval table and its immutability triggers.
- [ ] Re-run and inspect Worker CI after the latest approval-gate commits; do not claim this newest change is tested until the run is green.
- [ ] Implement the TDLib/TeleDrive-derived owner pull client that consumes the approved queue and downloads the exact Telegram channel messages.
- [ ] Add public delivery/streaming storage only after the no-login playback architecture is resolved and approved.
- No bot token, webhook, Cloudflare deployment or remote D1 migration has been configured or deployed.


### Native TDLib port milestone (2026-12-20)
- [x] Added TDLibX `com.github.tdlibx:td:1.8.56` from JitPack, matching the reviewed TeleDrive Android dependency.
- [x] Added Android Keystore AES-GCM encrypted storage for owner API credentials and the TDLib database key.
- [x] Added owner-only TDLib auth state flow for phone, login code, and 2FA password.
- [x] Added an in-app Telegram owner setup screen; no credentials are committed or sent to Cloudflare.
- [x] Added Cloudflare owner-approved queue client and a coordinator that resolves only the approved channel/message pairs through the owner's TDLib session, checks the reported file size, downloads and imports to app-private storage.
- [ ] Native CI run `50590331410` is in progress; inspect its result and fix all compile failures before claiming this port builds.
- [ ] Add resumable range streaming bridge into LibVLC; current coordinator performs a full local import, not progressive streaming.
- [ ] Add a secure owner Cloudflare session/login flow and connect the approval queue to the app UI.
- [ ] Test Telegram login, channel membership, approved-message resolution and download on a real device.
- [ ] Public playback for anonymous viewers remains blocked on a delivery-origin decision; no R2 or paid storage enabled.
