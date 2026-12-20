# Implementation plan — The Little Detective

## Phase 0 — Repository and architecture
- [x] Verify the target repository and write permission.
- [x] Create project README, Flutter scaffold, CI workflow, and PROJECT_STATE.
- [x] Record full reference parity and Dictator engineering rules.
- [ ] Fix dependency manifest and establish a reproducible Android build.
- [ ] Separate app config, domain models, data repositories, presentation, and admin boundaries.

## Phase 1 — Foundation
- [ ] Localization (Arabic RTL / English LTR), design tokens, navigation, accessibility, reduced motion.
- [ ] App icon integration from the user's supplied image, with legibility checked at launcher sizes.
- [ ] Error/loading/empty/offline states and low-memory image loading.
- [ ] Local preferences, favorites, history, and watch progress.

## Phase 2 — Catalog and content
- [ ] Typed models for shows, episodes, movies, OVA, specials, characters, news, manga, quizzes.
- [ ] Repository abstraction with Firestore implementation after the correct app Firebase project config is supplied.
- [ ] Page size 20, explicit sort order, cursor pagination, no N+1.
- [ ] Dynamic content refresh/subscriptions without APK release.

## Phase 3 — Episode routing and playback
- [x] Pure routing foundation with configurable cutoff and exact Telegram URL validation.
- [ ] Load cutoff and fallback destination from trusted remote admin config.
- [ ] Admin-managed legacy link/quality CRUD.
- [ ] Admin-managed new-episode sources and quality CRUD.
- [ ] Player capabilities: seek, pause/resume, fullscreen, progress, previous/next, speed, subtitles/audio tracks where source supports them.
- [ ] Source capability validation; never promise playback unsupported by Drive/MEGA/provider.

## Phase 4 — Admin and security
- [ ] Secure identity integration and server-side RBAC.
- [ ] Catalog/media/image/news/comment/trivia/configuration management.
- [ ] Audit-friendly staff changes, moderation actions, maintenance controls.
- [ ] Default-deny security rules and negative tests.

## Phase 5 — Community and polish
- [ ] Search, ratings, characters, quizzes, manga, notifications.
- [ ] About page links: المتحري الصغير https://t.me/detective1196 and تطوير Dictator_EG https://t.me/Dictator_EG.
- [ ] Performance, offline, accessibility, localization and regression review.

## Phase 6 — Release
- [ ] CI green and APK artifact verified.
- [ ] Owner-provided signing config, SHA-256 verification and update metadata.
- [ ] Device install/smoke test and final parity review.
- [ ] Ship only after all release gates pass.
