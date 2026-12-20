# كونان المتحري الصغير

An Android-first Conan media app with a private, shared TeleDrive-derived library.

**User experience:** viewers see a normal Conan app: episodes, manga, news, movies and specials. They browse and watch without signing in. The TeleDrive-derived shared library is an implementation detail behind the app, not a generic cloud-drive screen.

**Central ownership:** only the owner can sign in to initialize the shared Telegram/TeleDrive account and connect the private storage channel. The owner appoints one administrator (manager). The administrator can approve/invite staff within delegated permissions; staff can submit episodes, manga and news through the app's bot-mediated publishing workflow. The owner remains the highest authority and sole controller of the central account.

The Android implementation is internally named TeleConnect while the product identity and launcher experience are **كونان المتحري الصغير**.

## Project documents
- [Product specification](docs/TELECONNECT_SPEC.md)
- [Conan content parity, design and artwork sources](docs/CONAN_CONTENT_PARITY_AND_DESIGN.md)
- [Cloudflare variables/secrets template](docs/CLOUDFLARE_CONFIGURATION_TEMPLATE.md)
- [Project state](PROJECT_STATE.md)
- [VLC-class player decision and test matrix](docs/PLAYER_ENGINE_DECISION.md)
- [Cloudflare Worker and D1 audit](docs/CLOUDFLARE_BACKEND_AUDIT.md)
- [Cloudflare deployment checklist (not deployed)](docs/CLOUDFLARE_DEPLOYMENT_CHECKLIST.md)
- [TDLib storage port plan](docs/TDLIB_STORAGE_PORT_PLAN.md)
- [Public playback delivery decision](docs/PUBLIC_PLAYBACK_ARCHITECTURE_GAP.md)
- [Telegram bot setup (not needed yet)](docs/TELEGRAM_BOT_SETUP.md)
- [Dictator engineering standards](docs/DICTATOR_ENGINEERING.md)

## Development workflow
SPEC → PLAN → BUILD → TEST → REVIEW → SHIP.

All rebuild work stays on `feature/detective-conan-mega-rebuild` until reviewed. The reference website is design-only; it is not embedded in the Android app. No credentials are committed. No production backend, bot, or Telegram owner session is configured until explicitly deployed and tested.
