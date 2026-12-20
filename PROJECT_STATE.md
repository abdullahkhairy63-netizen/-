# PROJECT_STATE — المتحري الصغير | The Little Detective

## Identity
- Arabic: المتحري الصغير
- English: The Little Detective
- Android-first Flutter app.
- Target repo: https://github.com/abdullahkhairy63-netizen/-
- Reference (read-only): https://github.com/wacs25732-hub/little--detective--mothari
- User-supplied rainy Conan image is the selected app-icon artwork; binary asset still needs to be added and launcher-size checked.

## Engineering contract
SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.
See docs/DICTATOR_ENGINEERING.md. No unapproved paid services, no R2, no VPS requirement, no feature cuts, no invented media URLs/tokens, no secrets in source, no success claims without evidence.

## Approved product scope
All sections in docs/REFERENCE_PARITY.md remain in scope: home, episodes/seasons, movies, OVA, Specials, characters, news, manga, quizzes, search, favorites, watch history/progress, bookmarks/notes, ratings, settings, notifications, user profile, admin CMS, content/image/news/trivia management, staff RBAC, dynamic updates.

### Episode and manga routing
- Episode bootstrap cutoff: 1122, only a temporary default; it is never a hardcoded permanent rule.
- The owner/admin can change the episode cutoff, route mode, destination URLs, and per-item links at runtime without publishing a new APK.
- Episodes routed to the bot show the explicit action label "التشغيل في البوت" and open only the exact admin-managed Telegram deep link; opaque start tokens are never guessed.
- Episodes routed to the app show "التشغيل داخل التطبيق" only when an admin-managed source is configured and compatible with the in-app player (HTTP Range/HLS or another supported stream).
- Manga chapters use the same bot-versus-in-app routing capability, but have their own independently configurable routing policy/cutoff so the admin can manage manga separately from episodes.
- Each manga chapter can have its own bot link or in-app page/source, optional multiple qualities, and editable/replaceable/disableable links.
- Manga chapters routed to the bot show "الفتح في البوت"; chapters routed to the app show "القراءة داخل التطبيق" only when a real readable source is configured.
- Missing links produce an explicit unavailable state; no placeholder destinations or guessed Telegram tokens.
- Route mode, cutoffs, URLs, and per-item links must be loaded from the app's own trusted remote admin configuration/backend so changes apply without an APK update.

### Admin and security
- Do not collect Telegram passwords, Telegram login codes, or 2FA passwords.
- Use an independent app-specific admin account (username + password), not Telegram login.
- First owner account must be provisioned through a one-time secure bootstrap; no public self-registration.
- Store password hashes server-side; enforce role permissions on the backend; never ship admin secrets in the APK.
- Default-deny security rules, owner isolation, staff-only notes, strict payload validation.
- Reference owner credentials/email are not automatically this app's owner.

## Repository work completed
- [x] Verified target repository exists and integration has push permission.
- [x] README and Flutter scaffold created.
- [x] PROJECT_STATE, Android CI workflow, ignore file and widget test created.
- [x] Episode/MediaLink model and configurable-cutoff route resolver created.
- [x] Route tests created for cutoff, missing token, and newer source routing.
- [x] Reference parity, Dictator engineering standards, and implementation plan documented.
- [x] Typed catalog models and page container created.
- [x] Firestore repository uses page size 20 for shows, episodes, and news.
- [x] App identity/about/bootstrap constants recorded.
- [x] Firebase, auth, secure storage, local notifications, cache, playback, and local DB dependencies added.
- [x] Home dashboard redesigned to reduce duplicated navigation: episodes and movies are prominent primary tiles, latest news is a featured card, and secondary sections use compact tiles. Bottom navigation is simplified to Home, Favorites, and Settings.
- [x] Honest empty states prevent placeholder/demo catalog data from appearing as real content.
- [x] Local favorites and bounded watch history/progress persistence implemented with unit tests.
- [x] Staff role/capability model added with identity matching and least-privilege tests; UI hints only, not a security boundary.
- [x] Legacy episode resolver supports an optional explicitly admin-approved Telegram fallback and rejects non-Telegram fallback destinations; tests cover both paths.
- [ ] Extend the configurable route resolver and admin CMS to manga chapters, with an independent manga routing policy/cutoff, explicit bot/app action labels, and per-chapter quality/source management.
- [x] CI analyzer configured so informational notices do not fail the run; warnings/errors remain fatal.

- [x] Fixed analyzer warning caused by an unused section description constructor parameter.

## Verification status
- GitHub Actions is enabled and runs on pushes.
- Run #61 (`a473314`) passed analysis, tests, debug APK build, and artifact upload for the reference content sections.
- Run #61 (`a473314`) passed analysis, tests, debug APK build, and artifact upload for the imported reference sections.
- Run #65 (`33889bc`) and subsequent CI attempts cover interactive trivia, character details, search, local favorites, and legacy quality routing; check the newest run before claiming these latest changes have a successful APK artifact.
- CI generates the missing Android scaffold and patches the generated Gradle app file to enable core library desugaring and add `desugar_jdk_libs`. The dependency-presence check now specifically tests `desugar_jdk_libs`, avoiding a false positive from the enablement flag.
- CI job now has a 30-minute timeout to prevent a stalled Gradle build from blocking the queue indefinitely.
- No verified APK artifact yet.
- [x] Received and validated the owner-supplied Android Firebase client config: project `divc-9fe05`, package `com.dictatoreg.the_little_detective`.
- [x] Stored the client config at `firebase/google-services.json`; CI copies it to `android/app/google-services.json` after generating the Android platform.
- [x] Updated CI to generate Android with `--org com.dictatoreg` and apply Google Services Gradle plugin `4.4.2`.
- [ ] Confirm the Firebase-enabled CI run passes; do not claim the APK is ready until the artifact is produced.
- Supplied icon image is not yet committed as an asset.

- [x] Replace the section-wide empty screen for reference-backed sections with native rendering of verified bundled seed records.
- [ ] Replace the latest-news placeholder with live app-backend news; no static news records exist in the reference seed.
- [ ] Implement the admin entry point and secure independent app-specific admin authentication (username/password), owner bootstrap, password reset, and server-enforced RBAC. Telegram sign-in is out of scope.
- [x] Import a versioned local seed from the reference repository: 2 shows, 11 episode records (one draft; 4 episodes have user-confirmed links), 6 movies, 14 characters, 12 trivia questions, and 5 manga chapter metadata entries. No news records or playable links were present in the static seed.
- [x] Add native section rendering for imported episodes, movies, Specials, characters, trivia, and manga metadata. Clearly label the limited seed and do not represent it as the complete archive.
- [x] Add character detail sheets with biography, role, aliases, and portrait.
- [x] Add interactive trivia answers with result feedback and explanation.
- [x] Add catalog search across episode/movie/character/manga records.
- [x] Connect the Favorites tab and item controls to the existing on-device LocalLibrary store.
- [x] Add widget tests for reference episodes, catalog search, and locally persisted favorites.
- [x] Add a quality chooser for the four legacy episodes with exact user-provided Telegram links (episodes 1, 2, 3, and 6); other episodes remain unavailable unless an admin supplies their real links.
- [ ] Connect dynamic news and full catalog data to this app's own backend; do not reuse reference credentials or private Firebase configuration.

## Reference content audit (2026-12-20)
- The reference repository contains a small static seed: 2 show records (episodes and movies), 8 episode records (one draft), and 6 movie records. The app seed additionally includes 3 minimal episode entries solely to attach the user's exact supplied Telegram links for episodes 2, 3, and 6. This is not a complete episode archive.
- Static reference files also contain 14 character profiles, 12 trivia questions, and 5 manga chapter metadata entries.
- No static news seed was found in `initialData.ts`; news is handled through the site's dynamic store/catalog. Do not invent news items.
- The reference includes 22 named character/brand image assets in `public/assets/aistudio`; migrate only assets that are actually used and keep the APK lightweight.
- The reference's live catalog also integrates Firestore and optional Google Sheets. Do not copy its Firebase credentials, admin email, or private backend configuration into this app. Import only data that is verifiably public/authorized, then use this app's own backend.

## Current next steps
1. Confirm the latest home-screen regression tests and debug APK build.
2. Convert verified reference seed records into app-native data models and render real episodes/movies, character profiles, trivia, and manga metadata.
3. Build the separate app-admin authentication and server-enforced RBAC; no Telegram login.
4. Add the app's own backend configuration and secure dynamic catalog/news once the owner provisions it.
5. Complete playback, CMS, notifications, remaining reference parity, and image optimization.
6. Add the supplied app icon and run full regression/release gates before producing the APK.

## Live content delivery groundwork (2026-12-20)
- [x] Added typed manga chapter catalog records with per-chapter route mode (bot or app), bot URL, reader page list, publication state, and ordering metadata.
- [x] Added Firestore snapshot stream APIs for the latest 20 published episodes, news items, and manga chapters. New publications, edits, and removals in those first-page feeds are observable without an APK update.
- [x] Added publication filters to paginated catalog reads so drafts are not exposed to users.
- [x] Kept page size at 20; older records continue through cursor pagination rather than an unbounded listener.
- [x] Adjusted widget tests to avoid waiting forever on intentionally repeating image placeholder animations and to scroll the search tile into view.
- [ ] Connect these stream APIs to native screens and a local offline cache.
- [ ] Configure the app-owned Firebase project, initialize Firebase at startup, and deploy reviewed security rules/indexes before enabling live access.
- [ ] Implement admin CMS publishing, notification opt-in controls, and push delivery for selected announcements.
- [ ] Verify end-to-end: publish a news item, episode, and manga chapter from the admin account and confirm they appear on a second device.
- Note: these are repository-level foundations only. No Firebase credentials/configuration are present, so live syncing and push notifications are not active yet.


## Firebase Android setup (2026-12-20)
- [x] Validated the uploaded `google-services.json`: project ID `divc-9fe05`, project number `282995416378`, Android package `com.dictatoreg.the_little_detective`, app ID `1:282995416378:android:9ea2b51ba3de9347830403`.
- [x] Added the standard Android client configuration at `firebase/google-services.json`. This is Firebase client configuration, not a service-account credential.
- [x] Updated Android CI to generate the correct package namespace (`com.dictatoreg`), copy the config into `android/app`, and apply the Google Services Gradle plugin.
- [ ] Verify CI analysis, tests, and APK build after Firebase Gradle integration.
- [ ] Create the Firestore database and enable the required Authentication provider in Firebase Console.
- [ ] Review and deploy restrictive Firestore security rules before enabling any live catalog or staff access. Never permit public role escalation or client-side owner self-promotion.

## Visitor access and Firestore rules (2026-12-20)
- [x] Confirmed product access model: ordinary viewers use the app without an account or sign-in screen; only staff enter the separate admin authentication flow.
- [x] Added a restrictive Firestore rules draft at `firestore.rules`: published catalog records are readable publicly; unpublished records and catalog writes require active staff; staff roles are UID-keyed and only the owner can manage staff; unknown paths remain denied.
- [ ] Do not publish `firestore.rules` yet. The current owner document contains `role: owner` only; add `active: true` (Boolean) before the owner can pass the rules' active-staff check.
- [ ] Validate the rules against the final collection schema and test them in the Firebase Rules Playground/emulator before publishing.
- [ ] Implement and test the admin-only email/password sign-in UI; keep normal visitor startup free of authentication.
- [x] Updated the widget-test scroll helper to use the target's actual scrollable ancestor rather than assuming the first Scrollable belongs to the active page.
- [ ] Confirm the new CI run passes all tests and produces a debug APK; the previous run failed 3 widget tests and skipped APK build.


## Newly confirmed admin workflow and publishing scope (2026-12-20)
- [x] Product decision: no Telegram sign-in. Staff application starts with a username and the one shared password agreed by the owner; the applicant then waits for explicit approval by the owner or an authorized manager before admin access is granted.
- [ ] Implement the pending staff-request queue, approval/rejection, activation/deactivation, and audit trail in the admin CMS.
- [ ] Preserve visitor mode: regular viewers do not create accounts or sign in.
- [ ] Admin CMS must manage posts/news (text, images, video/link attachments, draft/publish/hide/edit/delete), episode releases (episode number, metadata, route mode, sources, qualities, publish state), and manga chapter releases.
- [ ] Publishing a new episode or post should update public catalog feeds without requiring an APK update.
- [ ] Add in-app notification inbox/history and optional push notifications for selected new episodes and announcements; notification preferences and permission-denied behavior must be handled.
- [ ] End-to-end acceptance: submit a staff request, approve it as owner/manager, publish a news post and a new episode, and verify that a separate visitor device sees the updates and receives the configured notification.
- Security/implementation gate: the shared-password-plus-username request flow is the explicitly requested product behavior, but it is not yet implemented. Do not store the shared password or applicant password in Firestore or ship it in the APK. Before enabling it, choose a server-side verification mechanism compatible with the current no-cost constraint; Firestore client rules alone cannot safely verify a shared secret while keeping it secret. Until then, do not claim admin authentication is operational.


## Admin publishing implementation progress (2026-12-20)
- [x] Initialize the app-owned Firebase app during startup using the Android google-services configuration.
- [x] Add a visitor-facing staff access request entry and username form.
- [x] Add anonymous Firebase identity for request tracking; each pending request is keyed to the Firebase UID so approval can bind to one device identity rather than trusting a typed username.
- [x] Add Firestore rules draft for anonymous pending requests, owner/administrator approval, and role assignment; applicants cannot grant themselves staff access.
- [x] Add an admin content data layer for creating news posts and episode records, validating media URLs/Telegram links, publishing or saving drafts, and generating in-app notification records on publish.
- [x] Add a live in-app notification feed (latest 20) for published posts and new episodes.
- [ ] Implement the authenticated admin console UI for reviewing/approving/rejecting staff requests and for composing/editing/deleting news and episodes.
- [ ] Implement the requested shared-password verification through a trusted server. The current client intentionally does not transmit or store the shared password; a client-only check would be extractable and bypassable. Do not claim the shared-password gate is active.
- [ ] Enable Firebase Anonymous Authentication in the Firebase Console before testing staff request submission.
- [ ] Ensure the existing owner staff document has `active: true` (Boolean) so owner-only rules recognize it.
- [ ] Validate the complete Firestore rules against the actual schema in Rules Playground/emulator; do not deploy the draft yet.
- [ ] Verify the newest Android CI run; no APK readiness claim until analysis, tests, and build all pass.
- [ ] Push notifications are not implemented. Current work creates an in-app live feed only; FCM delivery requires a trusted server-side sender and user permission/token handling.
- [ ] End-to-end acceptance still required: submit request, approve it as owner/admin, publish news and episode, and verify the visitor feed on a separate device.

## Security draft repair (2026-12-20)
- Repaired the malformed `firestore.rules` draft: the staff-request match block had been interrupted by duplicated platform-config/comments blocks and an incomplete username regex.
- Restored a single complete default-deny ruleset covering public published catalog reads, active staff writes, owner/admin staff approval, anonymous UID-bound staff requests, public config, and moderated comments.
- This rules file is committed to GitHub only. It has **not** been deployed to Firebase and must pass the Firebase Rules simulator/emulator against the actual repository operations before deployment.
- The current owner staff document must contain `active: true` as well as `role: "owner"`; without it, owner-only rules intentionally deny access.
- The app still lacks the agreed secure username + shared-password sign-in bridge. Do not expose staff approval or CMS write controls until a trusted backend verifies credentials and issues Firebase custom tokens. Firebase client-side password checks are prohibited.
- Latest known Android CI run #98 was still in progress during review; inspect its final result before claiming a successful build.


## Cloudflare backend decision and phase 1 (2026-12-20)
- [x] User approved Cloudflare as the primary backend direction for upcoming project work.
- [x] Added a Cloudflare Worker API foundation under `cloudflare/worker`.
- [x] Added D1 schema/migration for staff accounts, pending staff requests, and hashed-IP login attempt windows.
- [x] Added owner-only one-time bootstrap endpoint, username/password login, 8-hour signed bearer sessions, current-account endpoint, pending-request review, role assignment, staff activation/deactivation, and session revocation by session-version increment.
- [x] Passwords are PBKDF2-HMAC-SHA256 hashes with unique random salts; no password or bootstrap secret is embedded in the app or repository.
- [x] Public staff requests are rate-limited and cannot receive access until owner approval.
- [x] Added Flutter Cloudflare API client, secure token storage, admin login page, owner/admin dashboard foundation, and staff request form using the Worker API.
- [x] Staff roles: owner, administrator, editor, moderator, viewer. Only owner can approve/reject requests, assign roles, or disable accounts.
- [ ] Create the D1 database in the user's Cloudflare account, replace the database ID placeholder in `wrangler.toml`, apply migrations, and configure Worker secrets.
- [ ] Deploy Worker and perform live security/API tests before setting `API_BASE_URL` in the Android build.
- [ ] Add Cloudflare Worker CI syntax checks and automated endpoint tests.
- [ ] Move catalog, episode/manga routing, news, comments, and notification writes behind the Worker in later phases.
- Existing Firebase project and Firestore data/rules are intentionally unchanged during this migration. Do not remove Firebase or publish the draft Firestore rules until Cloudflare parity and migration tests pass.
- No live Worker URL, D1 database, owner account, or deploy has been created yet. Repository implementation is not equivalent to a deployed backend.

- [ ] Benchmark the 210,000-iteration PBKDF2 path against the Workers Free 10 ms CPU-per-request limit before production use; do not reduce password hashing cost or switch plans without review.
- The old Firebase anonymous staff-request repository/rules are legacy migration artifacts only; the Flutter staff request screen now targets Cloudflare. Keep Firestore rules unpublished and do not rely on the old Firebase request path.

- Authentication detail retained from the approved product decision: the owner has a separate bootstrap password; approved staff use the shared team password stored only as the Cloudflare `STAFF_SHARED_PASSWORD` secret. Staff requests require that shared secret and remain pending until owner approval. Rotating the Worker secret rotates all staff login credentials.
- D1 migration `0002_shared_staff_password.sql` marks approved staff accounts as shared-password accounts; owner accounts remain individually PBKDF2-hashed.


## TeleConnect product pivot (2026-12-20)
- [x] Owner approved retiring the Little Detective website-linked product direction and rebuilding a new media app in this same repository.
- [x] Working product name set to TeleConnect (provisional; final brand can change).
- [x] Created isolated branch `feature/teleconnect-rebuild`; `main` remains untouched.
- [x] Replaced branch README with the new product direction.
- [x] Added `docs/TELECONNECT_SPEC.md` with the approved product and channel workflow.
- [x] Added `docs/TELEDRIVE_INTEGRATION_ASSESSMENT.md` documenting source review, architecture recommendation, risks, and acceptance tests.
- [x] Verified TeleDrive is Kotlin/Compose Multiplatform with Android/shared/UI modules, TDLib, Media3, Room, WorkManager, and minSdk 26; upstream repository declares Apache-2.0.
- [ ] Inventory existing Flutter features, Cloudflare Worker/D1 implementation, Firebase config/rules, and CI into keep/port/retire matrix.
- [ ] Inventory TeleDrive source modules, third-party notices, native libraries, and build toolchain before copying.
- [ ] Establish Kotlin/Compose Android build on the feature branch and verify a clean debug APK.
- [ ] Port TeleDrive storage engine with required attribution and notices.
- [ ] Implement new viewer catalog, built-in playback, download manager, and offline progress.
- [ ] Implement staff workflow: create request → channel bot post → staff upload → quality mapping → confirm → publish.
- [ ] Prove Bot API channel uploads are visible and playable through the owner's TDLib session; do not assume Bot API file IDs equal TDLib file IDs.
- [ ] Deploy Cloudflare Worker/D1 and configure bot secrets only after explicit account-side setup and security review.
- [ ] No production backend, Telegram bot, owner session, or APK has been deployed/built as part of this pivot yet.

- [x] Added `docs/REPOSITORY_MIGRATION_MATRIX.md`: keep/port/retire decisions for the existing Flutter app, Worker/D1, Firebase artifacts, and CI.
- [ ] Audit Worker source and D1 migrations endpoint-by-endpoint before extending them for content publishing and Telegram Bot API webhooks.
- [ ] Replace Flutter CI only after the Kotlin/Compose scaffold is ready; current workflow still runs Flutter and does not validate a Kotlin port.
