# Project State — كونان المتحري الصغير

## Product correction — 2026-12-20 (owner clarification)

The actual product is **كونان المتحري الصغير**. TeleConnect is only the internal engineering codename for the native Android/storage rebuild. The previous generic TeleConnect viewer framing is superseded.

- Ordinary users see a normal Conan app: episodes, manga, news/posts, movies, specials, OVA/ONA, search and built-in playback.
- Ordinary users do not sign in and do not see TeleDrive branding, cloud-drive folders as the primary product, owner setup or staff administration.
- The TeleDrive-derived shared library is an internal engine. All viewers browse the same central owner's library, as if it were their own, without receiving or sharing the owner's Telegram account/session.
- Only the owner can initialize the central Telegram/TDLib/TeleDrive account and connect the private storage channel, from a protected Settings area.
- There is one owner. The owner can appoint one administrator/manager. The administrator can invite/approve staff within delegated permissions but cannot access owner settings, central Telegram session or owner controls.
- Staff add episodes, manga and news through tracked bot/channel requests. The bot verifies exact uploads and approves when staff press Done. Bot approval allows central pull; it does not itself publish media.
- The central TeleDrive-derived client pulls approved files, verifies them and indexes them. Only complete, verified items/qualities become visible to viewers.
- No viewer Telegram login. No individual viewer drives.
- No R2, VPS, paid infrastructure, production deployment, remote D1 migration or main merge without explicit owner approval.
- The unresolved gate remains anonymous multi-viewer delivery from the shared library. A local owner TDLib session is not itself a public streaming origin; the implementation must prove a suitable no-login delivery path without assuming paid infrastructure.

Authoritative specification: [docs/TELECONNECT_SPEC.md](docs/TELECONNECT_SPEC.md).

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
