# TeleConnect

An Android-first media library and streaming app built around a Telegram-backed storage workflow.

**Product direction:** integrate a TeleDrive-derived storage client, a Telegram bot and a private storage channel, a staff publishing console, and an in-app media player.

The former Little Detective website-linked app direction is retired. This repository is being rebuilt on a separate feature branch; the existing `main` branch is preserved.

## Project documents
- [Product specification](docs/TELECONNECT_SPEC.md)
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

No credentials are committed. No production backend, bot, or Telegram owner session is considered configured until explicitly deployed and tested.
