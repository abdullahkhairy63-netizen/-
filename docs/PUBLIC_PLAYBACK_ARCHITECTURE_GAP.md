# Direct viewer Telegram playback

Status: direct-viewer playback path implemented in source; Android CI, real Telegram login, private-channel membership and device playback verification remain pending.

## Accepted architecture

- The Conan app is the only viewer experience. TeleDrive is an internal storage/streaming engine; its stock UI is not embedded.
- The Telegram storage channel remains private.
- Each viewer signs into Telegram on their own device through TDLib and joins the private storage channel once using an invite link when required.
- The viewer's device resolves the published Telegram chat/message reference with its own TDLib session and reads media bytes directly from Telegram.
- Playback stays inside the Conan app's LibVLC player. An ephemeral HTTP byte-range bridge binds only to 127.0.0.1 so LibVLC can seek. It is not reachable from the LAN or internet.
- The viewer's own mobile/Wi-Fi connection carries media traffic. The owner's phone is not a streaming origin and does not need to remain online.
- Telegram API credentials, phone login, code, 2FA password, TDLib database and session remain on the viewer's device. They are not sent to Cloudflare. Logout clears the local TDLib database key and session directory.
- Cloudflare provides catalog metadata, staff roles and bot approval state only. It does not proxy video bytes.
- The bot receives staff upload requests, correlates channel replies, validates expected qualities and records approval. Only bot-approved media references are returned by the public catalog. Catalog publication remains a separate manager action.

## Implemented source path

1. TelegramUserSession owns one local TDLib session per app installation, encrypted credential storage, phone/code/2FA authorization, private invite-link joining, message resolution and bounded random-access reads using TDLib DownloadFile + ReadFilePart.
2. TelegramSessionProvider supplies the local session to the viewer app.
3. TelegramAccountLoginActivity provides Telegram login and one-time private-channel joining. Settings links to this screen.
4. The public catalog returns Telegram chat/message coordinates only for bot-approved media. These coordinates are metadata, not Telegram credentials.
5. EpisodeQualityCatalogMapper maps those coordinates into actual available quality choices. No fake qualities are created.
6. ConanItemDetailDialog launches the player with the chosen message reference.
7. TelegramLocalMediaServer serves bounded HTTP byte ranges on loopback only; PlayerActivity opens that URL in LibVLC and shuts the local server down when the player closes.
8. TDLib reads are serialized within the local session to avoid competing range downloads for the same file.

## Explicit limitations and verification

- A private channel still requires each viewer's Telegram account to be a member. The login screen accepts an invite link and asks TDLib to join. No hidden access to private messages is claimed.
- Telegram may impose per-account rate limits, flood waits, file availability restrictions or concurrent download constraints. Test with multiple independent viewer accounts; do not promise unlimited scale.
- The local byte-range bridge is implemented but not yet proven against live TDLib on Android. Verify MP4/MKV, start/middle/end seeking, interrupted network, large files and multiple viewer devices.
- The app must never fall back to the owner-origin relay. The old owner relay service is no longer registered in the Android manifest. The owner relay classes, Worker endpoints, Durable Object binding and relay tests have been removed. The Worker does not proxy video bytes.
- No production Worker deployment, remote D1 migration, bot token, owner session, paid service or billing change has been performed.

## Acceptance tests

- A new viewer logs into their own Telegram account, joins the private storage channel and plays an approved episode.
- A second viewer account independently joins and plays the same episode without using the first viewer's or owner's session.
- The owner device can be offline while both viewers play.
- Seeking near the beginning, middle and end causes range reads from the viewer's own TDLib session.
- A non-member receives Telegram's access error; after joining, the same approved episode plays.
- Unapproved media never appears in the public catalog.
- No Telegram phone, code, password, API hash or TDLib database/session is transmitted to the Worker.

## One-time app configuration

Telegram API ID and API hash are application-level credentials, not each viewer's personal credentials. The Android build reads TELEGRAM_API_ID and TELEGRAM_API_HASH from Gradle properties or environment variables; GitHub Actions passes the matching repository secrets into the build. Once configured, viewers enter only their own Telegram phone number, login code and optional 2FA password. The debug-only fallback fields exist for development builds. Do not ship a release build without the app-level API credentials configured.
