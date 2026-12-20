# PROJECT_STATE — المتحري الصغير

## Identity
- Arabic name: المتحري الصغير
- English name: The Little Detective
- Platform: Android (Flutter)
- Repository: https://github.com/abdullahkhairy63-netizen/-
- Visual direction: dark cinematic mystery; supplied Conan-inspired reference image is the app-icon direction.

## Accepted scope
- Full catalog: home, episodes/seasons, movies, OVA, specials, characters, news, manga, quizzes, search, favorites, watch history, settings, notifications.
- Legacy episodes (default cutoff 1122): admin-managed Telegram deep links and quality choices. The cutoff is configurable; never hardcode it in app behavior. Never invent opaque Telegram start tokens.
- Episode 1123 onward: admin-managed external/direct video sources and qualities; in-app playback where the source supports streaming and HTTP Range.
- Admin CMS: catalog/media/link/news/comment management and configurable legacy cutoff.
- Dynamic content updates must not require an APK update.
- App releases are separate from catalog/content updates.
- Admin authentication must not collect Telegram passwords or login codes.
- No paid storage service or Cloudflare R2 dependency.

## Engineering rules
SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.
- Keep existing agreed features; no unapproved scope cuts.
- Optimize for low-memory Android devices.
- Lazy-load images and paginate catalogs (20 items + Load More).
- Avoid N+1 queries and SELECT *.
- Do not claim tests/builds passed until CI or a local build confirms them.
- Do not create new signing keys. Signed release delivery will use owner-provided signing configuration when available.

## Current status
- [x] Repository access verified (push permission).
- [x] Initial README committed.
- [ ] Flutter application foundation.
- [ ] Catalog/data layer and admin backend integration.
- [ ] Telegram deep-link routing and configurable cutoff.
- [ ] Video player and source validation.
- [ ] Admin CMS and secure authentication.
- [ ] Notifications, favorites, history, search, and remaining catalog sections.
- [ ] CI build, tests, review, and release verification.

## Important integration notes
The reference website is a source of product requirements, not a replacement for the native Android app. Backend credentials/configuration and actual media URLs must be supplied by the project owner/admin; do not fabricate them.
