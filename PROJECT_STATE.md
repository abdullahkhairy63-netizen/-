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

### Episode routing
- Bootstrap cutoff: 1122, only a temporary default.
- Trusted remote/admin config must supply the actual cutoff and optional fallback.
- At/below cutoff: exact admin-managed Telegram deep links, per-quality; opaque start tokens are never guessed.
- Above cutoff: admin-managed sources and quality choices; in-app playback only for compatible streaming/HTTP Range/HLS sources.
- Missing links produce an explicit unavailable state.

### Admin and security
- Do not collect Telegram passwords, Telegram login codes, or 2FA passwords.
- Use verified identity + server-side RBAC/allowlist.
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
- [x] CI analyzer configured so informational notices do not fail the run; warnings/errors remain fatal.

- [x] Fixed analyzer warning caused by an unused section description constructor parameter.

## Verification status
- GitHub Actions is enabled and has started Android CI runs.
- Latest checked run: Android scaffold generation, dependency installation, analysis, and all 21 tests passed. The APK build step remained in progress without a terminal result at last check; no artifact was available.
- CI generates the missing Android scaffold and patches the generated Gradle app file to enable core library desugaring and add `desugar_jdk_libs`. The dependency-presence check now specifically tests `desugar_jdk_libs`, avoiding a false positive from the enablement flag.
- CI job now has a 30-minute timeout to prevent a stalled Gradle build from blocking the queue indefinitely.
- No verified APK artifact yet.
- No Firebase project config has been connected yet; do not fabricate `google-services.json`, API keys, project IDs, or security rules.
- Supplied icon image is not yet committed as an asset.

- [ ] Replace placeholder latest-news panel and section empty states with live repository-backed data; do not invent sample content.
- [ ] Implement the admin entry point and secure independent admin authentication / official Telegram identity verification. Never request Telegram account passwords, login codes, or 2FA secrets.

## Current next steps
1. Verify the corrected Android core library desugaring configuration and complete debug APK build.
2. Add a reproducible Firebase initialization path once the app's actual Firebase project configuration is available.
3. Implement remote admin settings (cutoff/fallback) and secure staff access.
4. Complete native sections, player, admin CMS, and reference parity.
5. Add supplied icon image and verify launcher rendering.
6. Run full regression and release gates before producing APK.
