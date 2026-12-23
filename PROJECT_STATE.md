# MEGA REBUILD — authoritative status (2026-12-23)

The active product is **المتحري الصغير | Detective Conan** on the native Android app in `native/`. The active branch is `feature/detective-conan-mega-rebuild`. Supabase is the only approved backend. Cloudflare Worker/D1 are legacy and must not be called by the active app or deployed.

## Current verified source changes (not production deployment)

- Native first-launch status, owner bootstrap, storage-channel registration and viewer invite lookup now target Supabase Edge Functions.
- TDLib creates the private storage channel under the owner's Telegram account. It no longer searches for, adds or promotes the bot.
- The owner adds the bot manually as a channel administrator; Supabase verifies the bot has channel-post permission.
- One private storage channel is shared by episodes, manga, news, movies, specials and events.
- Bot requests are linked to one active upload session. Staff upload directly in the channel without replying to the request message, then send `/done`.
- The webhook records actual Telegram message references, file metadata and detected quality labels. It does not invent missing qualities.
- The app's content workflow separates review, verification and publication. Only approved/published media metadata is exposed to the viewer catalog.
- Staff authentication is Supabase Auth. The native staff panel now saves its refreshable session encrypted with Android Keystore.
- These changes are source-only. Supabase migrations/functions are not deployed, Telegram's production webhook is not changed, and no release APK is published.

## Remaining release gates

- [ ] Apply the new Supabase migrations and deploy the updated `staff-access`, `storage-channel`, `content-workflow` and `telegram-webhook` functions after review.
- [ ] Verify the existing Supabase owner account and storage-channel state; do not bootstrap a second owner.
- [ ] Test manual bot admin setup, `/done`, multiple actual qualities, review, verification and publication with a test item.
- [ ] Complete event/profile/comments/ratings/notifications features and validate catalog pagination.
- [ ] Confirm the latest native Android CI is green and test on the target Android device.
- [ ] Verify Telegram login, channel membership, LibVLC playback, seeking and network interruption recovery on-device.
- [ ] Keep `main` protected. Do not publish an APK or change the production Telegram webhook without explicit approval.

---

## Historical release acceptance gates (2026-12-20)
- [ ] Full Conan product UI and approved identity/assets; no generic TeleConnect UI, no unrelated website content.
- [ ] Viewer catalog, search, favorites, history, progress, profile, notifications and settings fully implemented and persistent.
- [ ] Owner bootstrap, Telegram bot/storage-channel setup, one manager, staff requests and server-enforced permissions fully functional.
- [ ] Atomic episode/chapter numbering and exact bot upload-request correlation, approval, verification and publication workflow.
- [ ] Viewer-owned Telegram session, private-channel membership and progressive in-app playback with seeking, interruption recovery and low-memory behavior proven on device.
- [ ] Offline downloads/resume and manga reader/offline chapters fully functional.
- [ ] Ratings, comments, replies, reports and audited moderation fully functional.
- [ ] CI green; install/update verified on the target Android device without changing applicationId or signing keys.
- [ ] Final review of every agreed feature; no release claims before evidence.

Current active branch: `feature/detective-conan-mega-rebuild`.
Protected branches: do not modify `main`; do not deploy production Worker/D1 or publish a release without explicit approval.

---

# Project State — كونان المتحري الصغير

## Current approved architecture — 2026-12-20

The product is **كونان المتحري الصغير**. TeleConnect is an internal engineering codename; TeleDrive-derived code is an internal storage/playback engine, not the viewer-facing product.

- [x] Viewers sign in to Telegram with their own account inside the app and join the private storage channel using their own account.
- [x] Viewer TDLib sessions and database keys stay local on each viewer device. No viewer phone, code, 2FA password or session is sent to Cloudflare.
- [x] The viewer device reads approved Telegram message bytes directly through TDLib and plays them inside the Conan app.
- [x] The owner owns/configures the private storage channel but is not a media origin or relay. The owner device need not be online and does not handle viewer traffic.
- [x] Cloudflare Worker/D1 handles catalog metadata, staff roles, bot approval state and APIs only; it does not proxy video bytes.
- [x] Bot approval is a workflow gate; approval alone does not mean publication/readiness. Only catalog-approved media references are visible to viewers.
- [x] Staff login is separate from Telegram login. Hierarchy: one owner → one manager/administrator → ordinary staff. The manager cannot appoint another manager or access owner-only settings/session.
- [x] App-level Telegram API ID/hash are configured once by the developer at build time; viewers use their own Telegram login.
- [ ] Real-device tests and end-to-end bot approval workflow remain release gates.

Authoritative specification: [docs/TELECONNECT_SPEC.md](docs/TELECONNECT_SPEC.md).

## Latest implementation status

- [x] Viewer-local TDLib login and private-channel join flow added.
- [x] Direct Telegram message resolution and bounded local byte-range bridge added to the in-app player path.
- [x] Cloudflare owner relay, video proxy and relay Durable Object removed; Cloudflare no longer carries video bytes.
- [x] Catalog exposes approved Telegram message references for viewer-direct resolution.
- [x] Native staff/manager login, staff access request, manager dashboard, approval/rejection and staff activation UI added to Android Settings.
- [x] Worker permissions delegated to the manager for ordinary staff administration; manager cannot appoint another manager or alter an administrator account.
- [x] Worker syntax and prior tests passed for the permission change. The first new permission-test run exposed a mock database gap; the test stub was corrected and awaits CI rerun.
- [x] Android debug build passed for viewer-direct playback (run 50625691539); a newer build including the native staff screen is running.
- [ ] Verify the new manager/staff permission tests and latest Android build.
- [ ] Add GitHub Actions secrets TELEGRAM_API_ID and TELEGRAM_API_HASH before production release. Never share them in chat.
- [ ] Real-device playback tests: Telegram login, private-channel join, fresh-session message resolution, start/middle/end seek, large MP4/MKV, network interruption and two independent viewer accounts while owner device is offline.
- [ ] End-to-end test the bot request → exact media reply → Done approval → catalog visibility workflow with a test item.
- [ ] Validate native staff login and manager workflow against the Worker only after explicit deployment approval.

## Release boundary

No Worker deployment, remote D1 migration, production release, main merge or signing-key change has been performed. The current work stays on feature/teleconnect-rebuild. Existing signing secrets and central update flow must be preserved; do not generate replacement signing keys.

## Existing implementation inventory (historical progress; verify current branch before relying on each item)

The following implementation was added on `feature/teleconnect-rebuild` in prior work. It is not a claim of end-to-end product completion:
- Native Kotlin/Compose shell under `native/`, internal app ID `com.dictatoreg.teleconnect`.
- LibVLC player prototype and controls.
- TDLibX dependency and encrypted owner credential/session-key storage.
- Owner Telegram login/setup screen and approved-media pull coordinator (full local import; progressive streaming bridge is not complete).
- Cloudflare Worker/D1 catalog, staff auth foundations, Telegram webhook, exact-request upload correlation, bot approval records and owner-approved pull queue.
- Episode quality selector/mapper scaffold; not yet connected to the final Conan screens.
- CI and migration tests have run in earlier commits; always inspect the latest branch CI before claiming current build success.

## Outstanding implementation gates

1. Replace the generic TeleConnect test home screen with the Conan viewer experience.
2. Hide owner Telegram/TeleDrive setup behind a protected owner-only Settings flow; no public owner sign-up.
3. Enforce one owner and the owner → administrator → staff hierarchy server-side.
4. Implement the manager's staff invitation/approval capabilities with strict delegated permissions.
5. Connect the Conan catalog screens to the actual API and quality data.
6. Separate bot approval, central pull, verification and publication states; approval must not mark a file ready.
7. Prove a no-login shared-library playback/delivery mechanism for large files, seeking/range requests and multiple viewers without unapproved paid infrastructure.
8. Integrate and test the TeleDrive-derived client beyond the current TDLib pull prototype.
9. Run CI after coherent changes and inspect the logs; build/test on a real Android device before claiming compatibility.

No production deployment, remote D1 migration, R2 bucket, VPS, bot token or owner Telegram session has been configured by this work.


## Conan UI and content restoration milestone (2026-12-20)
- [x] Inspected the previous Flutter app and its imported reference catalog before expanding the native UI.
- [x] Recorded the existing viewer sections: episodes, movies, OVA/Specials, manga, characters, quizzes, news, search, favorites, watch history/progress, notifications, profile/statistics and settings.
- [x] Added `docs/CONAN_CONTENT_PARITY_AND_DESIGN.md` to prevent invented sections and preserve existing product scope and design requirements.
- [x] Imported a sanitized local reference seed into the native app (2 roots, 11 episodes, 6 movies, 14 characters, 12 quiz items, 5 manga index items, 0 news); removed legacy Telegram watch/download links.
- [x] Added a native Conan home/catalog scaffold with existing sections, local reference listing, search and in-memory favorites.
- [x] Added Coil image loading dependency for lazy artwork presentation.
- [ ] Replace in-memory favorites with persistent local storage; implement watch history, progress, notes, notification preferences and profile statistics.
- [ ] Connect catalog sections to the paginated Cloudflare API and approved media quality model.
- [ ] Add TMDB artwork enrichment only after owner configures a key; keep provider credentials out of the APK and add attribution. IMDb API access is licensed through AWS Data Exchange and is not assumed free.
- [ ] Verify latest native CI and fix any compile/runtime issues before sharing a new APK.


## TeleDrive source merge milestone — 2026-12-20

- [x] Kept the Conan app as the only product shell; no stock TeleDrive app/UI clone was added.
- [x] Added the first TeleDrive-derived random-access byte-source contract and bounded read-ahead cache inside the existing Conan native player package.
- [x] Added a Media3 DataSource bridge and its datasource dependency to the same Android app module.
- [x] Kept the existing player engine in place until the new transport is connected and tested.
- [ ] Connect the byte source to the existing TDLib owner session using actual offset/limit file reads and update-driven readiness.
- [ ] Wire Media3 transport to the existing episode/quality selection flow.
- [ ] Run Android CI and device tests before claiming progressive playback.

## Conan detail and pre-player quality flow — 2026-12-20

- [x] Replaced the generic item alert with a full-screen Conan detail view.
- [x] Added video-kind classification for episode and movie catalog records; specials retain their source kind.
- [x] Restricted the quality UI to video items. Manga, characters, trivia, news and other non-video items do not render a quality selector.
- [x] The detail view only forwards an explicitly playable quality URI to the player; the player receives one URI and has no quality-switching UI.
- [x] Added anonymous Worker catalog metadata retrieval by the episode parent slug and episode number; only `ready` media rows returned by the public endpoint are mapped into the detail page.
- [x] Corrected imported episode type classification: legacy `type=manga` on episode records no longer hides the video quality area; only explicitly marked specials remain specials.
- [x] Added a build-time `TELECONNECT_API_BASE_URL` Gradle property; no Worker hostname or secret is hardcoded in the APK.
- [x] Display only actual indexed quality labels and file sizes. A ready metadata row without a public playback URL is visibly disabled; it cannot launch the player.
- [ ] Connect the central library's slug/entry identifiers to the imported seed records in D1; the API expects `conan-episodes` as the parent slug and matching `entry_number` values.
- [ ] Implement a tested anonymous public byte-range delivery origin without R2/VPS; Worker metadata alone does not deliver media bytes.
- [ ] Run and inspect Android CI after the latest commits; no successful build is claimed yet.
- [ ] Verify back navigation and player launch using a real short-lived public playback URL.

## Media approval vs ingestion vs public readiness — 2026-12-20

- [x] Fixed the approval lifecycle: Telegram Done approval no longer sets media assets to `ready` or publishes catalog records.
- [x] Added D1 migration `0007_media_ingestion_state.sql` with separate `queued/imported/failed` ingestion state and import size/SHA-256 metadata.
- [x] Owner-only approved queue now returns only assets still queued for TDLib ingestion.
- [x] Owner TDLib import coordinator acknowledges completed local imports to the Worker with byte size and streamed SHA-256; imported assets remain non-public until a compliant delivery origin exists.\n- [x] Added an owner-only import panel to the existing Telegram setup screen for Worker URL and ephemeral owner bearer token; the token is masked and not persisted.
- [x] Public catalog exposes only imported quality metadata (or separately ready assets), never Telegram identifiers, and maps pending imported rows as disabled qualities.
- [x] Added explicit episode-entry publish endpoint gated on imported media.
- [x] Replacement flow now queues the candidate and preserves the existing ready variant until a separate readiness transition; migration `0008_media_replacement_tracking.sql` records the relation.
- [x] Worker CI passed JavaScript syntax, Telegram route security tests, and D1 migration validation for the worker change set (run 50617045748).
- [ ] Latest Android CI is queued/running after the owner import panel change; inspect its final Gradle result before claiming native build success.
- [ ] Public byte-range delivery remains blocked under current no-R2/no-paid-video-delivery/no-VPS constraints. Cloudflare public Tunnel is not a permitted video workaround; see `docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md`.


## Shared Telegram public-range relay milestone — 2026-12-20

- [x] Added a Cloudflare SQLite Durable Object as the single owner-origin WebSocket relay; no media file is stored in Cloudflare.
- [x] Added owner-only 30-day scoped relay tickets, separated from normal owner login tokens and invalidated by owner session-version changes.
- [x] Added anonymous HTTP GET/HEAD byte-range endpoint gated on published + imported media.
- [x] Added public catalog playback URLs only for media that is actually ready and imported.
- [x] Added Android foreground relay service using the owner's existing TDLib session; requests resolve by Telegram chat/message and read bounded byte windows.
- [x] Encrypted the relay ticket on-device using the existing Android Keystore AES-GCM store.
- [x] Added Worker unit tests for byte-range behavior, concurrent request correlation, ticket scope, publication gating and owner-offline behavior.
- [ ] Confirm the latest Cloudflare Worker CI and Android CI results after the final relay changes.
- [ ] Run Cloudflare local Durable Object integration tests with a real WebSocket runtime; current Node tests simulate the owner socket.
- [ ] Deploy only after owner approval and configure the Worker/D1 Durable Object migration in the dashboard.
- [ ] Configure owner Worker login and start the relay service from the protected owner settings screen.
- [ ] Verify real Telegram streaming of >20 MB files, seek at multiple offsets, two simultaneous viewers, reconnect and low-end Android behavior.
- [ ] Confirm Android background/battery behavior on the owner's Android 13 device and monitor Cloudflare Free quota use.

The owner phone remains the only media origin and must stay online. If it is offline, anonymous playback is temporarily unavailable. No R2, VPS, paid Cloudflare upgrade, public Tunnel or duplicate media store has been introduced. See [docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md](docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md).


## Telegram-only indexing and live news feed — 2026-12-20

- [x] Replaced the owner-side full-file download/import action with metadata indexing and a 64 KiB Telegram byte-range probe; no complete media copy is written to app storage.
- [x] Added owner-only `/indexed` transition to mark a Telegram message ready only after its message metadata, file size and probe range are verified.
- [x] Replacement activation is transactional: the old ready quality is retired only when the replacement passes indexing.
- [x] The relay service reuses up to four bounded TDLib byte sources, serializes reads, refreshes stale sources once and evicts idle sources.
- [x] Added boot restoration for the encrypted owner relay configuration.
- [x] Added public `GET /v1/news` pagination (20 items) with a 72-hour `is_new` flag; the app refreshes news on launch and when the news section is opened, showing "خبر جديد".
- [ ] Confirm final Android CI after the latest indexing, source-cache, boot-receiver and news-feed changes.
- [ ] Confirm final Worker CI after the latest news route and indexing tests.
- [ ] Runtime verification still requires a real Telegram owner session and two viewer devices; no production deployment or real Telegram streaming test has been performed.


## Direct viewer Telegram playback pivot — 2026-12-20

The owner-origin relay architecture is superseded. The approved direction is a private Telegram storage channel plus per-viewer TDLib access.

- [x] Added a local per-install TelegramUserSession; TDLib credentials and database stay on the viewer device.
- [x] Added Telegram phone/code/2FA login screen and Settings entry.
- [x] Moved Telegram API ID/hash to one-time app build configuration; GitHub Actions reads TELEGRAM_API_ID and TELEGRAM_API_HASH secrets so viewers do not enter developer credentials.
- [ ] Add the app's Telegram API ID/hash to GitHub Actions secrets before producing the release APK.
- [x] Added private channel invite-link joining through the viewer's own TDLib account. Each viewer must join the private channel once; there is no bypass of Telegram channel membership.
- [x] Public catalog now exposes Telegram chat/message coordinates only for media with a bot approval record. Bot API file IDs are not used as TDLib file IDs.
- [x] Catalog publishing accepts bot-approved media without requiring an owner device to import it.
- [x] Added direct TDLib range reads using DownloadFile + ReadFilePart, with a session mutex to serialize range reads.
- [x] Added a loopback-only HTTP byte-range server for LibVLC; viewer media bytes go Telegram → viewer device → 127.0.0.1 player.
- [x] Removed owner relay foreground service and boot receiver from Android manifest.
- [x] Logout clears local TDLib database key and session directory.
- [ ] Run latest Android CI; earlier CI runs were cancelled by subsequent rapid commits and are not a pass.
- [ ] Live-test account login, private channel join, approved message access, range reads, seeking and playback on Android 13.
- [ ] Verify a second independent viewer account while the owner's phone is offline.
- [x] Removed owner-relay Worker endpoints, Durable Object binding, relay implementation and relay-only tests; Cloudflare does not proxy video bytes.

Architecture details and test gates: docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md.


## First-owner and empty approved catalog milestone — 2026-12-20

The approved product behavior is now explicit: the viewer catalog starts empty. No bundled demo episodes or fake media are shipped. Episodes become visible only after their catalog entry is published and its Telegram media has a bot approval record (or has completed the separately verified ready/imported state).

- [x] Added a singleton `platform_owner` D1 record binding the one platform owner to a Telegram user ID, private storage chat ID and viewer invite link.
- [x] Reworked first-owner bootstrap to require the one-time Cloudflare `BOOTSTRAP_TOKEN`, an authenticated owner Telegram identity, and Bot API verification that this Telegram user is the actual creator of the submitted channel.
- [x] Server also verifies that the platform bot is an administrator in that channel before accepting owner setup; subsequent owner registration attempts are rejected by the singleton owner record and legacy owner check.
- [x] Added native first-owner setup screen: viewer's local TDLib account creates the private channel, grants the bot channel-post rights, creates a viewer invite link, and submits the verified ownership details to Cloudflare.
- [x] Added a setup-status endpoint so the app can hide/disable first-owner setup after initialization.
- [x] Bot upload routing and approval checks now resolve the storage channel from the owner record; the verified owner Telegram account is automatically allowed to approve upload requests.
- [x] Added a public storage onboarding endpoint for the private channel invite link.
- [x] Removed the bundled `conan_reference_seed.json` sample catalog and changed the native repository to start with empty sections.
- [x] Added a paginated Worker endpoint for approved episode entries and connected the initial viewer episode fetch to it. The endpoint returns only published episode entries with bot-approved or verified ready media.
- [ ] Fix and pass the latest Worker CI after owner-bootstrap and approved-catalog tests; early runs caught an invite-link validation syntax issue, which has been corrected in the latest commit and awaits CI.
- [ ] Confirm Android CI for the new owner setup activity and TDLib channel-creation calls; compile/device verification is not yet complete.
- [ ] Automatically fetch the stored invite link and join it after a viewer signs into Telegram; the current login screen still has a manual invite-link field.
- [ ] Finish loading/pagination for movies, specials and other media types from the same bot-approved catalog; no bundled sample content should return.
- [ ] Configure Worker secrets `BOOTSTRAP_TOKEN`, `TELEGRAM_BOT_TOKEN`, `TELEGRAM_WEBHOOK_SECRET`, `SESSION_SECRET`, plus the bot webhook URL/approver settings. Never put these secrets in the APK or chat.
- [ ] Apply D1 migration `0009_platform_owner_bootstrap.sql` only after explicit deployment approval.
- [ ] No Worker deployment, remote D1 migration, main merge, release signing or APK publication has occurred.


### Latest validation update

- [x] Worker CI passed after the owner bootstrap, approval-only episode catalog, and single-manager restriction changes (runs 50630611104, 50630644918, 50630648197).
- [x] Added a unique D1 index limiting the platform to one administrator/manager; the owner receives a clear conflict if trying to approve a second manager.
- [x] Viewer Telegram login now fetches the stored private invite link from the Worker and attempts automatic channel joining after login.
- [ ] Android CI for the latest owner setup/channel creation/automatic join changes is still pending; no APK is ready to share from these commits.


### CI and build configuration — 2026-12-20

- [x] Latest Worker CI passed after the final owner Telegram-ID type correction (run 50630760337).
- [x] Native Gradle now reads `TELECONNECT_API_BASE_URL` from either a Gradle property or environment variable; Android CI receives the repository variable `TELECONNECT_API_BASE_URL`.
- [ ] Latest Android CI run 50630819094 is queued. The preceding native run was cancelled during a newer commit and is not counted as a build pass.
- [ ] Before building a usable APK, configure GitHub repository variable `TELECONNECT_API_BASE_URL` with the deployed Worker HTTPS base URL and repository secrets `TELEGRAM_API_ID` / `TELEGRAM_API_HASH`.

## Native build repair — 2026-12-20

- [x] Latest Worker CI passed after owner bootstrap and first-owner status test stabilization (run 50633181737).
- [x] Inspected the latest Android CI failure (run 50633168859): the TDLibX `ChatAdministratorRights` constructor call supplied 15 Boolean arguments while the pinned artifact requires 16.
- [x] Added the missing least-privilege Boolean argument in `TelegramOwnerSession.kt`; the bot still receives only the channel posting/editing permissions intended by this setup.
- [ ] Re-run Android CI on the repaired commit and inspect the complete Gradle result before declaring the APK build successful.
- [ ] Real-device test owner bootstrap, bot admin assignment, private channel invite, viewer auto-join and playback. No production Worker deployment, D1 migration or APK release has been performed.


## Cloudflare + Telegram bot preparation — 2026-12-20

- [x] Reviewed the current Worker, Telegram webhook, first-owner bootstrap, D1 migrations, Wrangler config and deployment workflow.
- [x] Confirmed the bot workflow is implemented in `cloudflare/worker/src/telegram_routes.js`; it sends upload requests, indexes channel replies, checks authorized approver IDs and records immutable approvals. This is Worker-hosted bot logic, not a separate VPS process.
- [x] Completed the local secret template with `SESSION_SECRET`, one-time `BOOTSTRAP_TOKEN`, `TELEGRAM_BOT_TOKEN` and `TELEGRAM_WEBHOOK_SECRET`; no actual credentials were added to Git.
- [x] Updated Cloudflare setup docs for repository/branch linking, D1, Worker variables/secrets, bot setup and safe deployment order.
- [x] Fixed manual deployment workflow to target `teleconnect-db`, matching `wrangler.toml` (previously it referenced a different D1 database name).
- [x] Worker CI passed after these changes (run 50635711474; commit 9ae1162011a7f2c949c294b67096033cc46eb925).
- [ ] Owner must create/select D1 database `teleconnect-db` and replace the Wrangler placeholder with its actual database ID.
- [ ] Owner must configure Cloudflare Worker Secrets and Variables; bot token has not been entered and webhook has not been registered or tested with the live bot.
- [ ] No Cloudflare GitHub production build, Worker deployment, remote D1 migration, or live Telegram bot test has been run.

## Owner bot control panel milestone (2026-12-20)

- [x] Added owner-only Telegram bot controls to the native in-app management dashboard: inspect webhook status, pending update count and Telegram's last webhook error; request webhook registration.
- [x] Bot controls are rendered only for the verified `owner` role. The Worker endpoints remain owner-only; UI visibility is not the security boundary.
- [x] Bot token and webhook secret are never entered into the app. They remain Cloudflare Worker secrets.
- [x] Rewrote bot setup documentation to match the current private-channel, per-viewer TDLib architecture; no owner media relay or Cloudflare video proxy.
- [ ] Verify native Android CI for the bot dashboard change (run triggered; pending).
- [ ] Configure D1, Worker secrets/variables, app API base URL and GitHub Telegram API ID/hash only during the later setup stage.
- [ ] Create the owner account and private channel on a real device; verify the bot is a channel administrator with minimum required rights.
- [ ] Deploy only after explicit approval, then register and test the live webhook end-to-end. No live bot, owner account, channel, D1 migration or Worker deployment has been performed.
- [ ] Follow-up UI text line-break correction committed as `c2207b11d8d9fa1a5b69f26865472045e756d569`; Android run `50639546141` is still building the preceding UI commit `94d68464c4817a667067de88a3d52e0e522c215f`, so the latest branch head has not yet received a final CI result.

## Owner setup and bot readiness panel expansion (2026-12-20)

- [x] Owner dashboard status now distinguishes a webhook that exists from one that matches the configured Worker URL.
- [x] Owner dashboard status includes the one-time owner Telegram ID, private storage channel ID, and whether the bot is an administrator in that channel; it never returns the private invite link.
- [x] Added Worker test coverage for a stale/mismatched webhook URL and owner-only channel readiness status.
- [x] Expanded bot setup documentation with these owner dashboard checks.
- [x] Cloudflare Worker CI passed on commit `baee95dec91ec9be08beb7f8c4d0f3888e69ea8b` (including the owner channel/webhook status test).
- [ ] Android CI for latest owner dashboard changes is running on commit `75932f33b136e6297f7713a8443bae3607535036`.
- [ ] No live bot, Cloudflare D1, Worker secrets, webhook, owner account, or private channel have been configured. Deployment and remote migrations remain blocked pending explicit approval.


## Local viewer preferences milestone — 2026-12-20

- [x] Favorites are now persisted locally on the viewer device using app-private SharedPreferences; selections survive app restarts.
- [x] The Favorites screen now supports removing saved items directly.
- [x] No Telegram credentials, favorites or viewing preferences are sent to Cloudflare.
- [ ] Android CI for commit `b2ef2c6199a8cd08213b948fff4fe9b5d1f2a50b` is queued (run 50643100739); inspect the build before treating this change as validated.
- [ ] Watch history, playback progress and notes remain the next local-persistence tasks.


## Owner channel and bot links — 2026-12-20

- [x] Added the private storage invite link to the owner-only Telegram status response; ordinary catalog/viewer endpoints do not receive it from this status route.
- [x] Added owner dashboard copy actions for the bot deep link and private storage-channel invite link.
- [x] Removed the invite-link text field and manual join button from viewer Telegram login; the app continues to fetch and use the invite internally after Telegram login.
- [x] Bot token and webhook secret remain Cloudflare-only secrets.
- [ ] Validate Worker CI and Android CI for the latest link/dashboard changes.
- [ ] Verify live owner dashboard links, automatic viewer join, and bot channel-admin status after Cloudflare configuration and deployment.
- [ ] Note: automatic join still requires the app to receive the invite internally; hiding it from the UI does not make it inaccessible to a technically inspecting device. Per-viewer invite generation/revocation remains a future security hardening step.


## First-launch setup and role routing — 2026-12-20

- [x] Confirmed the previous debug APK was built from the native Android branch and that its home screen explicitly used Dictator personal branding. This visual issue is acknowledged and the full visual redesign is deferred to a later update as requested.
- [x] Added a first-launch backend status check to the native app. Before owner bootstrap, the app routes to the one-time owner setup screen; it does not expose viewer or staff entry first.
- [x] After owner initialization, the app presents two entry paths: ordinary viewing or staff/manager login and access request.
- [x] Removed the owner-bootstrap shortcut from ordinary Settings; owner bootstrap is only offered by the first-run gate.
- [x] Added local cache of successful owner initialization so an already initialized app can still open while temporarily offline.
- [x] Added Arabic one-time setup runbook at `docs/ONE_TIME_PLATFORM_SETUP_AR.md`, covering GitHub secrets/variables, Cloudflare D1/Worker, deploy, owner channel bootstrap, webhook registration, bot test and viewer playback test.
- [ ] Latest Android CI for first-launch routing: run 50646963291; queued/in progress at time of update. Do not claim build success until completed.
- [ ] Cloudflare D1, Worker secrets, API base URL, Telegram API ID/hash, bot webhook and owner channel remain unconfigured. No deployment or remote migration has been performed.
- [ ] After CI passes, configure the required GitHub and Cloudflare values, deploy via the manual workflow only after reviewing the D1 ID, rebuild APK with the final Worker URL, then run the owner/viewer end-to-end test.


## One-time Cloudflare + Telegram bootstrap hardening — 2026-12-20

- [x] Owner setup status now reports bootstrap availability only when the bootstrap token, bot token, webhook URL and webhook secret are all configured.
- [x] Owner bootstrap registers the Telegram webhook automatically after verifying channel ownership and bot administrator status; setup stops with a clear error if webhook registration fails.
- [x] Native owner setup discovers the bot username from the Worker instead of asking the owner to type it.
- [x] Native channel creation explicitly adds the bot as a member before promoting it with post/edit-only administrator rights.
- [x] Viewer invite link remains generated automatically during private-channel creation and stored with the singleton owner record.
- [x] Worker test suite passed after updating the bootstrap-status fixture (run 50647572906).
- [ ] Latest Android build after channel bot-membership and owner setup UI changes is queued (run 50647602845); do not distribute until it succeeds.
- [ ] Configure Cloudflare D1 ID, Worker variables/secrets and GitHub Actions deployment credentials; no Cloudflare deployment or remote D1 migration has been run.
- [ ] Test full owner setup against a real Telegram bot and channel, including bot membership/promotion, webhook delivery, private invite generation and viewer auto-join.
- [ ] Test playback with a fresh viewer account on a real Android device; a passing CI build is not proof of live Telegram access.


## Newly approved viewer and content requirements — 2026-12-20

These requirements supersede older historical notes where they conflict. The current viewer architecture remains per-viewer TDLib direct access to the private Telegram storage channel; no owner relay, Cloudflare video proxy, external player handoff, legacy deep-link routing or bundled sample content.

- [ ] Embedded VLC-style playback is a release requirement, with actual progressive Telegram range streaming, quality selection before playback, fullscreen, seeking, speed, audio/subtitle controls and a clear non-streamable fallback.
- [ ] Optional resumable downloads and offline playback; cache cleanup is separate from downloads and must preserve account, ratings, comments and watch progress.
- [ ] Implement an in-app manga reader with vertical/page modes, zoom, last-page restore, lazy page loading and optional offline chapters. The current catalog model does not yet represent manga page assets; add an explicit approved page-asset model before wiring the reader.
- [ ] Add immediate viewer ratings/comments after watching, one editable rating per viewer/episode, average/count, staff replies, report/hide tools and audit events.
- [ ] Add viewer-controlled notifications for published content and manager notifications for staff access requests.
- [ ] Keep the public catalog empty until real approved content is added. No bundled demo data, placeholder links, legacy redirects or routing cutoffs.
- [ ] Administrative-only number slots: episodes 1–1225 and manga chapters 1–1000. The next add action allocates the next number atomically; numbering slots are never viewer-facing catalog entries.
- [ ] Staff add flow generates the numbered title and tracked bot request automatically; approval, media verification and publication remain distinct states.
- [ ] Test progressive playback and seek using a real private-channel media message and two independent viewer accounts; test manga page assets and offline reading before release.

The Kotlin compile repair was committed to `feature/teleconnect-rebuild` in commits `56212cc` and `5fa69c5`. Native CI run 50657404491 was triggered for the second commit; do not claim it passed until its final result and APK artifact are checked.


## Work log — 2026-12-20
- Created a clean rebuild branch from the previously reviewed native implementation; `main` remains untouched.
- Removed the unrelated imported reference-seed asset. The viewer catalog repository now returns empty lists by default.
- Added typed public catalog retrieval for published movie, special, OVA, ONA, manga, news and post records from the Worker `/v1/catalog?type=...` endpoint. Episodes continue to use the approved episode endpoint. OVA/ONA are grouped into the dedicated OVA/ONA section while specials remain separate.
- Wired these remote collections into the Android home/catalog state. No bundled episode/movie/character sample items are injected.
- Added a persisted local notification-preference toggle and the agreed official channel, developer and support links in Settings.
- Reworked the content detail screen colors/branding to match the app's dark navy/cobalt/crimson identity and removed the unrelated “DICTATOR ARCHIVE” label.
- Build verification is pending for the latest commit. No live Worker/D1 migration, bot bootstrap, Telegram viewer login, media playback, notifications delivery, or device install has been claimed or tested yet.

- Follow-up: modeled OVA/ONA as a separate collection so it does not get mixed into the Specials section; both collections are now represented independently in the viewer catalog.

- Playback detail lookup now treats movie, special, OVA and ONA catalog records as standalone media when requesting approved quality variants; episode/chapter records retain entry-based lookup.

- Follow-up: ONA items now open the same in-app video detail and quality-selection path as episodes, movies, specials and OVA.

- Catalog connection failures now set a visible load-error state instead of being silently presented as an ordinary empty library.

- Added device-local watch history and periodic playback-position/duration/completion persistence; the new History tab lists items actually opened in the in-app player. This is local-only and does not yet sync across devices or implement server-side progress.

## Numbered viewer slots — 2026-12-21
- Updated spec: show empty numbered slots to viewers, with an empty-state message on opening; movies remain manually added.
- Added paginated Worker endpoint /v1/catalog/slots?type=episodes|manga&start=1 with virtual slots, initial ranges 1–1225 and 1–1000, and published entry metadata only. Added unit test source; tests have not been verified in CI.
- Remaining: connect Android viewer and staff screens, confirm parent slug mapping and publication semantics, implement atomic staff slot selection/next allocation and editing, test integration and build. No deployment, remote migration or release performed.

## Numbered viewer UI — 2026-12-21
- Added paginated Android viewer screens for episode and manga slots, connected to the public slot endpoint. Empty slots show an empty-state dialog; published slots open the existing detail flow. Manga page assets and reader are still pending.
- Android CI run 50773628694 was in progress for the new screen commit a1a5fc4; the later integration commit 291c6a5 needs its own build verification.
- Worker CI run 50772947997 passed for commit 0150205. Staff slot selection, atomic allocation, edit/upload flow, parent slug verification and end-to-end tests remain pending. No production deployment or release.


## Build safety correction — 2026-12-23
- [x] Disabled automatic signed-release build and GitHub Release publication on feature branches. Signed release is now gated to pushes outside PRs on `main` AND the explicit repository variable `ALLOW_SIGNED_RELEASE=true`.
- [x] Kept the feature-branch debug APK build enabled for verification.
- [ ] Verify debug APK build run 51213925899 before proceeding to the next native implementation milestone.
- [ ] Ads/rewarded-ad work is deferred; it is not part of the current build scope.


## Supabase catalog migration — 2026-12-23
- [x] Confirmed the connected Supabase project is healthy and contains the initial `catalog_items`, `catalog_entries`, and `catalog_media` tables; all three are currently empty.
- [x] Added least-privilege public SELECT grants and RLS policies: viewers can read published catalog items/entries and approved media only. No public write policies were added.
- [x] Revoked direct execution of the public `rls_auto_enable()` SECURITY DEFINER trigger function; Supabase security advisor now reports no warning findings.
- [x] Replaced Android public catalog and quality lookups with Supabase PostgREST requests using the publishable key; pagination remains bounded to 20 records.
- [ ] Verify Android compilation for the Supabase client and exercise real PostgREST queries against published test records.
- [ ] Remaining backend migration: owner/staff authentication and permissions, bot webhook/upload approval, numbered episode/chapter slots, characters, quiz data, manga page assets, comments/ratings and notifications. The legacy Worker is still used by bootstrap/staff flows until those are migrated; do not claim Cloudflare removal yet.
- [ ] Supabase currently has no catalog records, so empty viewer sections are expected until real content is added through the migrated admin workflow.


## 2026-12-23 — Supabase character and quiz catalog milestone

- Added `public.character_profiles` and `public.quiz_questions` in Supabase and committed the matching SQL migration under `supabase/migrations/`.
- Both tables have RLS enabled, public SELECT is limited to rows with `status = 'published'`, and anonymous/authenticated direct writes are revoked. Quiz rows require exactly four options and a correct-option index from 0 to 3.
- Android `PublicCatalogClient` now reads published characters and quiz questions from Supabase using 20-item offset pagination. The viewer loads both sections from Supabase; quiz detail shows four answer choices, checks the selected answer, and reveals the explanation.
- Supabase tables are currently empty. No imported character or quiz seed was inserted, so these sections remain empty until the approved content-management workflow populates them.
- Latest Android CI run after these changes: queued/pending at the time of this update; compilation is not yet verified. Release job remains gated off on the feature branch.

- Follow-up: numbered episode (1–1225+) and manga chapter (1–1000+) slot reads now use Supabase PostgREST rather than the Cloudflare `/v1/catalog/slots` endpoint. The Android screen still generates empty numbered placeholders locally and opens only published entries with approved media. Offset pages remain bounded to 20.


## Content workflow migration plan — 2026-12-23
- Documented scope, state transitions and acceptance criteria in docs/SUPABASE_CONTENT_WORKFLOW.md. This is a planning milestone only; no new bot or staff runtime integration has been deployed. Existing feature-branch work and production boundaries remain unchanged.

## Content workflow integration — 2026-12-23
- Added Supabase request, submission and approval helpers and connected a feature-branch Telegram request endpoint and webhook handlers.
- The new endpoint is POST /v1/admin/telegram/content-requests; requests use the configured storage channel and approval does not publish catalog records.
- Integration is not deployed or end-to-end tested. The Worker needs Supabase connection configuration and the content_workflow schema must be available through PostgREST before this path can run. Dedicated news-channel routing, verification, publication and admin UI integration remain outstanding. Legacy paths remain in place.
- No production deployment or main changes.


## Supabase-only backend migration — 2026-12-23 (authoritative; supersedes Cloudflare/D1 runtime notes above)

- [x] Owner approved moving the project backend away from Cloudflare. No further Worker/D1 implementation or deployment is authorized for this project.
- [x] Enabled Row Level Security on `content_workflow.requests`, `submissions`, and `approvals`; verified all three report `rls_enabled=true`.
- [x] Added private-schema Telegram update tracking and audit tables, with RLS enabled.
- [x] Added service-role-only SQL RPCs for idempotent Telegram update tracking, news intake, and Telegram approval. Private `content_workflow` tables are accessed through narrowly scoped RPCs; they are not opened to the public client.
- [x] Added Supabase Edge Function source at `supabase/functions/telegram-webhook/index.ts` and setup guide at `docs/SUPABASE_TELEGRAM_WEBHOOK.md`.
- [x] Added matching migration files under `supabase/migrations/`; migrations applied to the connected Supabase project.
- [x] Deployed the `telegram-webhook` Edge Function to Supabase with Telegram secret-header validation; no bot token/webhook secret has been configured and Telegram's production webhook has not been registered.
- [ ] Migrate the Flutter admin login, staff permissions, content verification/publication screens and request creation from the legacy Worker client to Supabase-backed Edge Functions/RPCs.
- [ ] Complete Supabase catalog CRUD, admin-managed episode routing/cutoff and manga page asset management; preserve all existing viewer features.
- [ ] Run SQL/RPC tests, Edge Function tests, Android debug CI and full Telegram test-channel workflow. No production bot or app release has been changed.

**Current truth:** the workflow and staff tables have RLS enabled. Both `staff-access` and `telegram-webhook` Edge Functions are deployed to Supabase. The Flutter admin login, staff requests and staff dashboard now call Supabase Auth/Edge Functions instead of `CloudflareApiClient`. Required staff/Telegram secrets are not yet configured, no owner account has been bootstrapped, and live Telegram approval/publication tests remain pending. Catalog administration and the remaining Firebase-backed features still need migration. `main` remains untouched.


## Supabase staff authentication migration — 2026-12-23

- [x] Added `public.staff_accounts` and `public.staff_access_requests`; both have RLS enabled and no direct client grants. Passwords remain in Supabase Auth only.
- [x] Enforced one owner and at most one administrator with unique partial indexes.
- [x] Added a server-side `staff-access` Edge Function source for first-owner bootstrap, shared-password staff requests, login-state checks, request approval/rejection, staff listing and activation/deactivation.
- [x] Staff approval is atomic through a service-role-only RPC; role checks are enforced by the Edge Function, not the Flutter UI.
- [x] Replaced active Flutter admin login, staff request and dashboard API calls with the Supabase Auth/Edge Function client. The app uses only the public publishable key; refresh tokens are stored in secure storage.
- [x] Added a separate personal password field to staff requests; the shared team invitation password is not reused as the account password.
- [x] Added setup guide at `docs/SUPABASE_STAFF_AUTH.md` and Edge Function JWT mode in `supabase/config.toml`.
- [x] Deployed the `staff-access` Edge Function to Supabase (version 3); managers can manage ordinary staff but cannot view/change the owner or administrator account or appoint another administrator. `STAFF_SHARED_PASSWORD` and one-time `OWNER_BOOTSTRAP_SECRET` still need to be configured, and no owner account has been created.
- [ ] Bootstrap the owner once, then verify login, pending request, approval, role restrictions and staff deactivation with test accounts.
- [ ] Latest Flutter CI run #178 is queued after updating the empty-catalog fallback and widget tests; inspect analyzer, test and debug APK results before treating Flutter integration as validated.
- [ ] Remaining backend migration: move catalog administration, episode/chapter slot creation and routing, media verification/publication, comments/ratings, notifications and remaining Firebase-backed features to Supabase. The migration is not complete.
- [ ] No production app release, main merge or Cloudflare deployment.

- [x] Corrected the optional local reference-seed fallback: when no seed exists, catalog/search/favorites screens now receive an empty dataset instead of failing navigation. No sample records were reintroduced.
- [x] Replaced outdated widget assertions for deleted sample episodes/characters with tests for the approved empty catalog, empty search and empty favorites states.
