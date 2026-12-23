# المتحري الصغير | Detective Conan

The active release target is the native Android app in `native/` (Kotlin + Jetpack Compose), with a private, shared TeleDrive-derived library. The Flutter client in `lib/` is retained as legacy reference code, not the Android release target.

**User experience:** viewers see the Conan app only: episodes, movies, specials, OVA/ONA, manga, characters, news, posts, events and competitions. Browsing the public catalog does not require an account; playback uses each viewer’s own Telegram account and requires membership in the private storage channel. The storage engine is an implementation detail, never a generic cloud-drive screen.

**Central ownership:** only the owner can sign in to initialize the shared Telegram/TeleDrive account and connect the private storage channel. The owner appoints one administrator (manager). The administrator can approve/invite staff within delegated permissions; staff can submit episodes, manga and news through the app's bot-mediated publishing workflow. The owner remains the highest authority and sole controller of the central account.

The Android implementation is internally named TeleConnect while the product identity and launcher label are **المتحري الصغير | Detective Conan**.

## Backend direction

Supabase is the only approved backend for the active rebuild. Cloudflare Worker/D1 files and documents are historical reference only and must not be deployed or used by the app. The branch contains the new Supabase webhook/storage/content workflow source. The live project still has the previous `staff-access` v7 and `telegram-webhook` v5 deployments; the new migrations and Edge Functions have not been deployed.

## Project documents
- [Supabase content workflow](docs/SUPABASE_CONTENT_WORKFLOW.md)
- [Supabase Telegram webhook setup](docs/SUPABASE_TELEGRAM_WEBHOOK.md)
- [Product specification](docs/TELECONNECT_SPEC.md)
- [Conan content parity, design and artwork sources](docs/CONAN_CONTENT_PARITY_AND_DESIGN.md)
- [Project state](PROJECT_STATE.md)
- [VLC-class player decision and test matrix](docs/PLAYER_ENGINE_DECISION.md)
- [TDLib storage port plan](docs/TDLIB_STORAGE_PORT_PLAN.md)
- [Public playback delivery decision](docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md)
- [Dictator engineering standards](docs/DICTATOR_ENGINEERING.md)

## Development workflow
SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.

All rebuild work stays on `feature/detective-conan-mega-rebuild` until reviewed. The reference website is design-only; it is not embedded in the Android app. No credentials are committed. The previous Supabase functions remain deployed, but the new migrations/functions and production Telegram webhook changes are not live. No APK release or main-branch merge has been performed.
