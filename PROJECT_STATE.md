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

These requirements supersede older historical notes where they conflict as of this milestone. The viewer architecture remains per-viewer TDLib direct access to the private Telegram storage channel; no owner relay, Cloudflare video proxy, external player handoff or bundled sample content. The later 2026-12-21 Conan routing requirement below supersedes the earlier "no legacy deep-link routing" note: the legacy cutoff and links are now admin-managed in D1.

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


## Approved account, publishing and rewarded-ad gap review — 2026-12-21

- [x] Compared the requested first-owner / viewer / staff flow against the current native app, Worker and D1 migrations.
- [x] Added `docs/FEATURE_GAP_PLAN.md` with the target flow, reuse inventory, missing work, implementation order and release gates.
- [ ] Implement first-run Viewer / Staff role selection and owner-only first-run bootstrap UX.
- [ ] Bind staff requests to a verified Telegram identity; current staff request API accepts username/password and does not itself prove Telegram identity.
- [ ] Complete viewer registration/account-state UX while keeping TDLib phone/code/2FA/session local to the device.
- [ ] Finish app-side series/season/episode publishing and one-to-three quality upload-request UI against existing Worker APIs.
- [ ] Add remote rewarded-ad configuration and an in-app provider adapter. No ad network has been selected; switching to an SDK not already included may require an APK update.
- [ ] Add tests for owner singleton lock, viewer/staff role paths, Telegram identity binding, publishing lifecycle and ad reward/fallback policy.
- [ ] Run current Worker and Android CI, then real-device tests. No production deploy or APK release is implied by this planning commit.

## Release identity and About credits hardening — 2026-12-21

- [x] Added the About section credit: **تطوير: Dictator_EG** / **@Dictator_EG**, with the app version read from BuildConfig.
- [x] Removed the CI behavior that generated a fresh random signing key for every APK. Release CI now restores the existing keystore from `ANDROID_KEYSTORE_BASE64` and uses the existing password/alias secrets, preventing updates from silently changing signing identity.
- [ ] Verify the newest native CI run reaches signature verification and artifact upload using the existing key. If a required secret is missing or invalid, the build must fail clearly; do not generate a replacement key.
- [ ] Continue the implementation gaps in `docs/FEATURE_GAP_PLAN.md`: Telegram-verified staff requests, full publishing UI, complete persistent viewer features, and rewarded-ad integration after provider selection.
- [ ] No production deployment, D1 migration, main merge or release has been performed.

## Conan identity and first-run clarity — 2026-12-21

- [x] First-owner welcome screen now uses the approved app icon asset rather than a text placeholder; the icon asset itself was not altered.
- [x] First-run role choice now clearly distinguishes user registration from moderator/admin access and explains that Telegram login is required when starting private-channel playback.
- [x] Replaced leftover generic archive branding in the detail screen with the correct **المتحري الصغير / عالم كونان** identity.
- [ ] Verify the newest Android CI run for the exact latest native commit, including APK signing-certificate verification and artifact upload.

## Viewer registration and Conan publishing increment — 2026-12-21

- [x] Viewer entry now opens the existing TDLib Telegram login flow instead of silently entering the catalogue without registration.
- [x] After Telegram authentication, the app joins the private storage channel; on success it returns to the Conan catalogue. Join failures remain visible and retryable.
- [x] Added authenticated staff API to list existing catalogue entries for a series (up to 100), with role enforcement and tests.
- [x] Added staff UI to choose the Conan series, select an existing episode or create a new numbered episode, choose requested qualities (1080p/720p/480p), and send an upload request to the Telegram bot.
- [x] Fixed editor login dashboard loading so editors are not blocked by staff-administration endpoints they are not permitted to access.
- [ ] Verify the latest Android build for the viewer-login and publishing UI changes, including signature verification.
- [ ] Verify the latest Worker CI run after the new entry-list tests.
- [ ] Staff registration still requires server-verifiable Telegram identity binding before release; a client-supplied Telegram ID must not be trusted.
- [ ] Rewarded ads remain provider-unselected and must stay disabled/non-blocking until an SDK is selected and integrated.
- [ ] No Worker deployment, D1 migration, main merge, or production release performed.

## Telegram-bound staff registration — 2026-12-21

- [x] Added one-time, expiring Telegram identity challenges for staff applications. The bot verifies the actual Telegram sender through a private `/start` deep link; the API stores only a hash of the challenge token.
- [x] Staff request API rejects client-supplied Telegram IDs without a verified challenge, prevents duplicate Telegram identities, and consumes the challenge with the pending request.
- [x] Approved staff records inherit the verified Telegram identity; owner bootstrap also records the verified owner Telegram ID on the staff record.
- [x] Staff request screen now creates the bot deep link, opens Telegram, checks verification, and only then enables request submission.
- [x] Added D1 migration `0011_staff_telegram_identity.sql`; it has not been applied to production.
- [ ] Verify latest Worker CI after all Telegram challenge tests and schema checks.
- [ ] Verify latest Android CI after staff publishing and Telegram challenge UI.
- [ ] The Telegram bot webhook must be registered before staff deep-link verification can complete; app should show a retryable pending state if not active.

## Admin-managed Conan episode routing — 2026-12-21

- [x] Added D1 migration 0012_legacy_episode_routing.sql: legacy_cutoff is stored in catalog_routing_settings, initially 1122; the Android app does not hardcode this cutoff.
- [x] Added D1 migration 0013_episode_external_playback.sql for per-episode direct HTTPS video sources.
- [x] Added owner/editor API to change the cutoff, add/replace/clear each episode's Telegram bot deep link, and manage post-cutoff external playback sources.
- [x] Public catalog now returns legacy-routed episodes even without uploaded media, and returns external-source-only episodes after the configured cutoff.
- [x] Android episode details open legacy bot links for the legacy route and play configured HTTPS video sources inside the app; existing approved Telegram quality playback remains available.
- [x] Staff screen supports editing the cutoff, looking up any episode by number, editing/clearing the bot deep link and editing/clearing a post-cutoff HTTPS source.
- [x] Added an idempotent admin action to create missing published episode-number slots from 1 through the current cutoff; no manual 1,122-row creation is required.
- [x] Public episode catalogue now pages 100 at a time in numeric episode order, and Android follows cursors to load all returned episodes.
- [x] Staff dashboard now lists open upload requests, shows Telegram approval and received media, checks all requested qualities, and publishes only after bot approval; publishing closes the associated upload request.
- [x] Worker CI run 50708616796 passed: 44 tests, 0 failures, JavaScript syntax and all 13 D1 migrations validated.
- [x] Added Worker tests for route visibility, cutoff changes, deep-link validation, external-source assignment and enforcement of the cutoff.
- [x] Latest Worker CI run 50708272901 passed: 42 tests, 0 failures, JavaScript syntax and all D1 migrations including 0012 and 0013 validated.
- [ ] Latest Android Release CI run 50708634593 is queued/pending for the latest upload approval and publishing UI; signature verification and artifact upload are still pending.
- [ ] Apply migrations 0012 and 0013 only after explicit production deployment approval. They have not been applied to production.
- [ ] Test real legacy bot deep links and post-cutoff video URLs on an Android device. Direct HTTPS media URLs are supported; DRM/login-gated watch pages are not guaranteed to play.
- [ ] Rewarded ads remain unconfigured and non-blocking. No ad SDK/provider has been selected.
- [ ] No Worker deployment, production D1 migration, merge to main, or production release has been performed.

## Latest signed build artifact — 2026-12-21

- [x] Android Release run 50706527510 built version 0.4.0 / versionCode 4, package com.dictatoreg.teleconnect, on commit 887ee452b0b4ca1da9bd87dc63e54e6f02bd112d.
- [x] CI verified APK v2 signature and printed the existing signing certificate fingerprint; package metadata check passed.
- [x] APK SHA-256: b3e3c53ffede4e0e094bc510968bd0ece980111a92056eddefb97a06c357f079.
- [x] Developer credit "تطوير: Dictator_EG" and "@Dictator_EG" is present in the About section.
- [ ] This older 0.4.0 artifact predates the current legacy-routing implementation and must not be presented as containing those changes.
- [ ] Latest routing build still needs CI completion, artifact/signature verification, and real-device testing.


## Media readiness and standalone bot hardening — 2026-12-21

- [x] Episode publication now requires an approved upload request and every requested quality to be fully indexed as `ready/imported`; Telegram approval alone cannot publish media.
- [x] Upload-request details now expose ingestion status. The staff screen distinguishes received files from imported/indexed qualities and enables publication only after every requested quality is ready.
- [x] Public episode and catalog APIs now expose only `ready/imported` media variants. A pending replacement upload cannot appear as playable while an older episode is already published.
- [x] Viewer-side quality mapping independently checks `status=ready` and `ingestion_status=imported` before enabling Telegram playback.
- [x] Public bot `/start` and `/help` commands no longer depend on a storage channel already existing. Upload/channel posts remain ignored until the owner storage channel is configured.
- [x] Worker CI passed after media readiness and publication enforcement (run 50709002923).
- [x] Worker CI passed after public-catalog readiness filtering (run 50709155726).
- [x] Worker CI passed after standalone bot command handling (run 50709245834).
- [ ] Latest Android Release CI run 50709245869 is queued; wait for build, existing signing-certificate verification, package check and artifact upload.
- [ ] The earlier signed artifact from run 50706527510 is built from commit 887ee452b0b4ca1da9bd87dc63e54e6f02bd112d and does not contain the current publication/readiness fixes. Do not distribute it as the latest build.
- [ ] Test a real bot `/start` after webhook registration, owner bootstrap, staff deep-link verification, upload reply, owner approval, TeleDrive ingestion/indexing and viewer playback on Android.
- [ ] No Cloudflare Worker deployment, production D1 migration, merge to `main`, or production release has been performed. Rewarded ads remain disabled until an ad provider/SDK is selected.


## Verified Android build — 2026-12-21

- [x] Run 50709245869 completed successfully for code SHA 4366f535fee701a9cd36ab9f8dc28fa494e5654c. Signed universal Release APK built, package metadata and APK v2 signature verified, and artifact uploaded.
- [x] Artifact: teleconnect-universal-release-apk, ID 17399796431, archive SHA-256 6ea7d9805c6f2c498fd62f2daf8f1a4783bb0b59c74e9ef16989f35e4f0c3405. Package com.dictatoreg.teleconnect, version 0.4.0 (4).
- [ ] Real-device testing and live Worker/Telegram integration remain pending. No production deployment or migration performed.
