# Shared Telegram library — owner-origin relay

Status: **implementation scaffold added; runtime validation and deployment remain pending.**

## Product contract

- Original media stays in the private Telegram storage channel.
- The Conan app is the only viewer UI. Viewers browse anonymously and never sign in to Telegram.
- One owner TDLib session resolves the approved channel message and reads requested byte ranges.
- After bot approval, the owner device indexes the Telegram message by metadata and a small 64 KiB range probe; it does not download or store the complete video locally.\n- The owner device keeps one outbound authenticated WebSocket to a Cloudflare Durable Object.
- Anonymous viewers request an HTTPS media URL. The Worker checks that the media asset is published and imported, then the Durable Object requests only the needed byte window from the owner's TDLib session.
- The relay forwards transient chunks only. It does not persist video files, create a second media library, or expose Telegram session credentials.
- Bot approval and content organization remain separate from ingestion and publication.

## Implemented code path

1. `cloudflare/worker/src/stream_relay.js`
   - One SQLite-backed Durable Object holds the owner's WebSocket.
   - Supports GET, HEAD, standard single HTTP byte ranges, suffix ranges, seek and chunked streaming.
   - Multiplexes independent viewer range reads with request IDs.
   - Rejects invalid/multipart ranges, bounds chunk size and in-flight reads, times out stalled owner reads.
2. `cloudflare/worker/src/index.js`
   - Owner-only ticket exchange endpoint: `POST /v1/owner/stream-relay-ticket`.
   - Ticket is scoped to the owner relay route, expires after 30 days and is invalidated when the owner's staff session version changes.
   - Owner WebSocket endpoint: `GET /v1/owner/stream-relay`.
   - Anonymous viewer endpoint: `GET|HEAD /v1/media/{assetId}/stream`.
   - Only assets with `status='ready'` and `ingestion_status='imported'` are relayed. Telegram chat/message identifiers are never returned in public catalog JSON.
3. `native/app/.../ApprovedMediaPullCoordinator.kt` (class `ApprovedMediaIndexCoordinator`) verifies approved Telegram message metadata and a 64 KiB byte-range probe, then marks the item ready. It does not create local media files.\n4. `native/app/.../OwnerStreamRelayService.kt`
   - Foreground Android service connects outbound to the Worker using the scoped ticket.
   - Resolves the Telegram channel message through the existing owner TDLib session and reads only the requested byte range.
   - Serializes TDLib reads to avoid concurrent range-download cancellation races.
   - The ticket is stored encrypted using Android Keystore-backed AES-GCM.
5. The public catalog now returns a playback URL only for ready, imported assets; the quality mapper enables playback only when that URL is present.\n6. `GET /v1/news` returns published news in pages of 20 and marks items as `is_new` for 72 hours. The app refreshes news on launch and whenever the news section is opened; new items display the Arabic label “خبر جديد”.

## Operational constraints

- The owner's Android device is the origin. It must be powered, online, signed in to Telegram and running the relay service. If it disconnects, public playback returns an unavailable response; there is no hidden fallback host.
- Android battery optimization, manufacturer background limits, mobile data/Wi-Fi stability and foreground-service restrictions can interrupt availability. The owner should keep the app unrestricted and the relay service running.
- Cloudflare Durable Objects are available on Workers Free with SQLite storage, but free usage quotas apply (including daily request and active-duration limits). This is not unlimited hosting. Do not upgrade or enable billing without explicit approval.
- Telegram remains the only persistent media store. The relay does not use R2, Tunnel, a VPS, Bot API file downloads or a second file archive.
- A 30-day scoped relay ticket is separate from the owner's normal login token. It cannot access staff/admin endpoints and can be revoked by changing the owner's session version.

## Verification status

Automated Worker tests cover byte-range slicing, suffix ranges, HEAD, invalid/multipart ranges, concurrent viewer request correlation, owner-offline behavior, ticket scope, public publication gating, metadata-only indexing, replacement activation, news new-badge expiry and forwarding of the requested Range header. These tests simulate the owner socket; they do not prove Telegram network playback.

Do not claim end-to-end playback is complete until all of the following pass on a real owner Telegram session and at least two viewer devices:

- A Telegram channel video larger than 20 MB streams without a full-file pre-download.
- HEAD and byte-range requests return correct Content-Length / Content-Range.
- Seeking near the beginning, middle and end works.
- Two or more viewers can seek and play without mixing bytes.
- Owner disconnect/reconnect and Telegram session recovery work.
- Viewer disconnect cancels work cleanly and stalled reads time out.
- Playback continues on the low-end Android device without memory growth or excessive battery drain.
- Free-tier quotas are monitored; no paid plan or paid service is activated.

No production Worker deployment, D1 migration, bot token, owner session or billing change is performed by this branch.
