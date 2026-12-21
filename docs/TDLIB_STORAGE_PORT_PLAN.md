# TeleConnect TDLib storage engine port plan

Status: active integration on `feature/teleconnect-rebuild`. The existing Conan app remains the product shell; selected TeleDrive storage/streaming primitives are being adapted into its player and owner storage layers. This is not a second TeleDrive app.

## Product boundary
TeleConnect remains our own Android application, UI, catalog, admin system and playback experience. We are not embedding or rebranding the TeleDrive application. We will port only the TDLib storage-client capabilities that our product needs, behind TeleConnect-owned interfaces.

## Relevant upstream implementation
Pinned review target: `Mahmud0808/TeleDrive` branch `master`, reviewed 2026-12-20.

- `android/.../core/telegram/TdLibTelegramClient.kt`: TDLib client lifecycle, login state handling, encrypted local database setup, channel discovery, channel creation, uploads, downloads, message history, file ranges, rate-limit retries, reconnect behavior and message-change tracking.
- `shared/.../core/telegram/TelegramClient.kt`: useful abstraction boundary; no TDLib types leak through the interface.
- `shared/.../core/telegram/TelegramAuthState.kt`, `TelegramCredentials.kt`, `TelegramFileInfo.kt`, `RemoteDocument.kt`, `RemoteDocumentPage.kt`, `TelegramUploadEvent.kt`, `TelegramDownloadEvent.kt`: portable data contracts.
- `android/.../core/media/TelegramDataSource.kt`, `PartedTelegramDataSource.kt`, `TelegramDataSourceFactory.kt`: Media3 byte-range streaming adapter over TDLib downloads.
- `shared/.../core/media/TelegramMediaByteSource.kt` and its buffered byte-source helper: offset-based file reads with bounded buffering.
- `TdlibDatabaseKeyProvider`, `TdlibNetworkWatcher`, `TelegramPacer`, `OwnWrites`, and `SafeLog`: supporting security, network and reliability helpers.

## How Bot API uploads connect to owner TDLib

Do not attempt to reuse a Bot API `file_id` as a TDLib file ID.

1. Bot API webhook receives a channel post and stores only the channel chat ID and message ID, plus file metadata and Bot API file references.
2. The owner signs into Telegram through TDLib on their own Android device and is a member of the same private storage channel.
3. TDLib requests the message using the same `chat_id` + `message_id` pair.
4. The returned TDLib message contains its own TDLib remote file ID and file metadata.
5. TeleConnect's storage adapter uses TDLib file APIs to resolve, download, request byte ranges and read file parts.
6. The player consumes a local cached file or a range-capable streaming adapter. The player engine is selected based on real format and seek tests.

This is the intended bridge between the bot and the owner's Telegram account. It must be proven with a real test file before production.

## Proposed TeleConnect interfaces

- `TelegramSessionManager`: owner-only TDLib auth/session lifecycle; stores the TDLib database key through Android Keystore-backed encryption.
- `TelegramStorageRepository`: create/find the private channel, enumerate messages, resolve media by chat/message IDs, upload and delete.
- `TelegramFileSource`: expose file metadata, bounded range reads, download progress and cancellation.
- `TelegramConnectionMonitor`: reconnect and surface offline/waiting states without blocking the UI.

No TDLib database directory, API hash, login code, 2FA password or session data is sent to Cloudflare. The app's local TDLib session is never shared with staff accounts.

## Player interaction

LibVLC remains the broad-format local-file playback engine. Telegram range streaming is a separate transport problem:
- First validate TDLib range reads and resume behavior.
- Compare a Media3 custom DataSource for adaptive/remote playback with downloading to a managed local file and handing that file to LibVLC.
- Do not bundle two full playback engines solely on assumption; measure APK size, memory and seek latency.
- Do not claim arbitrary Telegram cloud files can be streamed by LibVLC directly until a tested bridge exists.

## Dependency and licensing gate

- TeleDrive's current upstream Gradle catalog references `com.github.tdlibx:td:1.8.56` from JitPack.
- Maven Central also publishes `io.github.tdlibx:td-android:1.8.56-RC9`; this is a release candidate, so compare it with the pinned upstream dependency and inspect ABI/native packaging before choosing.
- TDLib's upstream license and the exact TDLib wrapper artifact license are not interchangeable assumptions; verify notices for the exact artifact and its native binaries.
- TeleDrive itself is Apache-2.0. Preserve license/copyright notices for any source files ported and mark modifications. Review all transitive dependencies separately.
- Never copy the TeleDrive app branding, assets or complete application UI into TeleConnect.

## Acceptance test
- Owner signs in locally using official Telegram authentication.
- Owner can see the configured private storage channel.
- Bot posts a test file into the channel as a reply to a request.
- Owner TDLib resolves the exact message ID and returns its own remote file ID.
- Test file metadata, duration, MIME/container and byte size match.
- Test download, interrupted download resume, random offset reads and seeking near beginning/middle/end.
- Verify unauthorized staff cannot access the owner's TDLib session or local database.
- Repeat on Android 13 low-memory hardware and record ABI, app size, memory and latency.


## Implemented native bridge (feature branch)
The TeleConnect Android module now uses the upstream TDLibX Android artifact `com.github.tdlibx:td:1.8.56` from JitPack, as used by the reviewed TeleDrive Android project. The app contains:
- `TelegramCredentialsStore`: AES-GCM encryption backed by Android Keystore for API credentials and the TDLib database key.
- `TelegramOwnerSession`: TDLib lifecycle and phone/code/2FA authorization, exact channel/message resolution, and full-file download.
- `ApprovedTelegramQueueClient`: HTTPS client for the owner-only Cloudflare approved queue.
- `ApprovedMediaPullCoordinator`: checks the exact approved message and imports the resolved media into app-private storage.

The owner setup screen asks for Telegram API ID/hash from `my.telegram.org`, then phone, login code and optional 2FA password. All values remain on the Android device. Do not send them to the Worker or commit them.

Important implementation boundary: this first port downloads an approved file completely before importing it locally. The byte-range helper calls are only a low-level starting point; progressive range streaming into LibVLC still needs a tested byte-source adapter and local playback bridge. No anonymous public streaming is implemented by this milestone.


## Integrated into the existing Conan player — 2026-12-20

The first source-level merge is now present in the existing repository under
`native/app/src/main/java/com/dictatoreg/teleconnect/player/stream/`:

- `MediaByteSource`: a small random-access contract, adapted from TeleDrive's byte-source boundary.
- `BufferedMediaByteSource`: bounded 512 KiB read-ahead cache; it never buffers a whole media file.
- `Media3ByteSourceDataSource`: Media3 transport adapter that exposes random-access reads to the playback pipeline.
- Added the Media3 datasource dependency to the existing Conan Android module.

These files are adapted integration code, not a copy of TeleDrive's application or UI. The existing Conan catalog and player remain the host. LibVLC is retained until the Media3/TDLib path is connected and device-tested; removing it before parity would risk breaking the current player.

### Remaining work for this integration slice

1. Adapt the upstream TDLib-backed `TelegramMediaByteSource` to the current owner session, including offset/limit reads, download progress updates, cancellation and retry.
2. Feed that source into `Media3ByteSourceDataSource` and the episode-quality playback route.
3. Verify byte-range reads, seeking, interrupted playback, concurrent reads and large-file behavior on Android 13.
4. Only after those tests pass, decide whether LibVLC can be removed or remains as a fallback for formats Media3 does not handle.

No anonymous public streaming capability is claimed by this code alone; this is the in-app player transport foundation.


## Architecture correction — viewer-owned playback session (2026-12-20)

The old owner-only session bridge is no longer the viewer playback architecture. The Conan app now has a per-install TelegramUserSession used by the viewer's own Telegram account. The viewer joins the private storage channel using an invite link and resolves the catalog's approved chat_id + message_id directly with TDLib. Playback reads byte ranges through TDLib ReadFilePart and a loopback-only HTTP bridge to LibVLC. The owner device is not required to be online. Bot API file IDs remain metadata only and are never used as TDLib file IDs. The old owner indexing/relay implementation is legacy and must not be required for playback.
