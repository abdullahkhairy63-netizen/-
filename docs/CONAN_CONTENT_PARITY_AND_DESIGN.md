# Conan App — Existing Content Parity, Design and Artwork Sources

Status: implementation reference for the owner-approved rebuild.
Product: **المتحري الصغير**. Engineering codename: TeleConnect.

## 1. Rule: restore existing product scope; do not invent sections

The native app must preserve the core Conan library while keeping the viewer navigation focused. The owner has removed Events, Posts and Trivia/Competitions from top-level viewer navigation; these must not reappear as prominent home tiles or bottom-navigation destinations. Do not add user-created/dynamic top-level sections or arbitrary categories.

### Main viewer sections recovered from the previous app
- Home.
- Episodes.
- Movies.
- OVA and Specials.
- Manga.
- Characters.
- News.
- Search.
- Favorites.
- Watch history and resume progress.
- Notifications.
- Profile and personal statistics.
- Settings.

### Existing experience features to preserve as product behavior
- Search across episodes, movies and characters; quick search/command-palette behavior where appropriate.
- Favorite and watched/unwatched filters, watch progress, continue watching and resume.
- Episode/season/movie progress tracking and personal watch notes.
- Character directory and detailed biographies.
- Quiz questions with four options, answer feedback and explanations.
- News cards and notifications for newly published episodes, movies and specials.
- Agasa assistant / Conan soundboard only if their existing behavior can be migrated cleanly and remains useful; they are not new top-level catalog categories.
- Staff/admin tools remain hidden from viewers and are governed by the owner → administrator → staff hierarchy.

### Existing content structure recovered from the imported reference seed
The current seed contains:
- 2 show/catalog roots.
- 11 episode records (some are drafts or specials).
- 6 movie records.
- 14 character records.
- 12 trivia records.
- 5 manga index records.
- 0 news records.

This is a limited descriptive seed, not a complete Conan archive. It must not be represented as the full episode/manga catalog. Draft records stay hidden. Old Telegram deep links and legacy watch/download URLs were deliberately stripped from the native seed: all playback must use the new approved central library workflow.

## 2. Design direction

Build a polished editorial entertainment product, not a generic admin template or a generic cloud-drive interface.

- Arabic-first RTL layout, with correct Arabic typography and optional English metadata.
- Dark cinematic foundation, restrained cobalt/blue highlights and controlled crimson accents.
- Clear hierarchy: featured hero, content rails, compact metadata, strong poster art, readable descriptions and calm controls.
- Consistent card geometry and spacing; no oversized decorative headings or excessive gradients.
- Real poster/backdrop artwork with graceful placeholders, lazy loading, memory/disk image caching and bounded image sizes.
- Detail screens should show title, synopsis, year, arc/season, runtime, available quality variants, cast/character links when available, and related content.
- Quality is selected on the episode/detail page before player launch; the player itself remains focused on playback controls.
- Use skeleton/loading, empty, offline, retry and image-failure states. Never display fake content or fake quality options.
- Support small screens and low-memory devices first. Avoid unbounded lists, image preloading, N+1 API calls and expensive animations.
- Keep the established sections; improve their presentation and navigation rather than creating new sections.

## 3. Artwork and metadata provider policy

### IMDb
IMDb now documents an official GraphQL API delivered through AWS Data Exchange. Access requires an AWS account, subscription/onboarding, API key and AWS credentials; costs/terms must be checked before use. IMDb's title-primary-image dataset includes hosted image URLs, but it is part of the licensed IMDb data offering. Do not scrape IMDb pages, hotlink undocumented endpoints, or assume an official IMDb image API is free.

Official references:
- https://data.imdb.com/documentation/api-documentation/
- https://data.imdb.com/documentation/api-documentation/getting-access/
- https://data.imdb.com/documentation/bulk-data-documentation/data-dictionary/title-primary-images/

### TMDB fallback for artwork
For a non-commercial project, TMDB offers an official API for movie/TV metadata and images. Poster/backdrop URLs are built from the configuration base URL, an allowed image size and the returned file path. If used, comply with the current TMDB terms, use its required logo/attribution and display the required notice in About/Credits. Commercial use requires contacting TMDB for licensing.

Official references:
- https://developer.themoviedb.org/docs/image-basics
- https://developer.themoviedb.org/docs/faq
- https://developer.themoviedb.org/reference/movie-images

### Implementation policy
- Use TMDB for poster/backdrop enrichment only after an API key is configured by the owner; keep the key out of the APK and place it in the Cloudflare Worker Secret named `TMDB_API_KEY`. A safe placeholder has been added to `.dev.vars.example`; it is not a real key.
- Use IMDb IDs/ratings only through an authorized IMDb data subscription or a user-provided licensed data source. Never invent an IMDb rating.
- Existing curated artwork URLs in the old seed may be used as temporary fallbacks only after their source/license and availability are checked. Do not bulk-copy third-party site assets into this repository without permission.
- Store provider, external ID, image path, language, attribution and last-verified timestamp with artwork metadata.
- Cache thumbnails and resize to the actual display slot; do not fetch original-size artwork for list cards.

## 4. Data and performance acceptance

- Catalog paging: 20 items per page + Load More (or a similarly bounded page size justified by tests).
- Search is debounced and server-backed for large catalogs; local filtering is for already-loaded small collections only.
- Images load lazily and are cached; failed images use a consistent placeholder.
- Home screen should not load every episode, character and image at startup.
- User favorites, history, progress and notes persist locally and sync only when a supported account model exists; ordinary viewers do not need Telegram sign-in.
- Every published item and quality must come from the backend's approved/verified state, never from the reference seed's old playback URLs.
- Test scroll performance, startup, memory, image cache behavior and playback on a low-end Android device before release.

## 5. Current native milestone

The feature branch now includes:
- A native Conan home/catalog scaffold.
- A sanitized local reference seed with legacy playback URLs removed.
- Initial sections for episodes, movies, OVA/Specials, manga, characters, quizzes and news.
- Search and in-memory favorites scaffolding.
- Image loading through Coil.

Still incomplete:
- Persistent favorites/history/progress and notification preferences.
- Live Cloudflare catalog integration and pagination.
- Real detail routes, episode quality selection and player launch from approved media.
- Owner-only Settings authentication and manager/staff UI.
- TMDB metadata enrichment and attribution screen.
- Public shared-library delivery for anonymous viewers.
- End-to-end testing and a green CI build for the latest changes.
