# Public playback delivery — no-R2 constraint and architecture blocker

Status: unresolved blocker for production playback. R2 is not approved and must not be introduced. No paid service has been created.

## The mismatch
TeleConnect's viewer requirement is public browsing/playback without a TeleConnect account. Telegram is currently the planned upload/archive channel.

The Telegram Bot API webhook can receive file metadata and message identifiers, but the standard Bot API `getFile` download path is limited to 20 MB. Telegram documents unlimited downloads only when running a Local Bot API Server, which requires hosting that server. A Cloudflare Worker calling the standard Bot API cannot bypass this limit.

The owner's TDLib session can access the same channel messages and download larger media, but that session is local to the owner's Android device. It cannot act as a reliable public streaming origin for every viewer.

Therefore, the current bot + local TDLib design does not yet satisfy large-file public playback for anonymous viewers.

## Viable paths

### A. Telegram archive + public media mirror (not approved; requires a separate decision)
- Staff continue uploading originals to the private Telegram storage channel.
- Owner's TDLib client resolves each channel message and transfers approved media to a public-delivery object store.
- Worker stores object keys and metadata; viewers receive byte-range capable media URLs without signing into Telegram.
- R2 Standard currently includes 10 GB-month storage, 1 million Class A operations and 10 million Class B operations per month, with no egress charge. Storage above the free allowance is billable; Cloudflare's published new-subscription Standard rate changes to $0.0185/GB-month from 2027-01-01.
- We can enforce a strict 10 GB cap and block further mirror uploads before any overage. No paid overage or billing activation without explicit approval.
- Telegram remains the private original/archive and upload workflow; R2 is only the public delivery cache.

### B. Telegram-only storage
- Keep files only in Telegram and use the owner's TDLib session for playback.
- This requires every viewer device to authenticate with its own Telegram account and have channel access, or accept playback handoff into Telegram.
- It does not satisfy the current anonymous in-app playback requirement.

### C. Self-host a Local Bot API Server or MTProto relay
- Can remove the standard Bot API download limit, but needs an always-on server/VPS or equivalent compute.
- This conflicts with the current no-VPS/no-paid-infrastructure constraint and is not recommended without a separate approval.

## Hard release gate
Do not claim public streaming of large Telegram files works until the selected path is implemented and tested with:
- a file larger than 20 MB,
- HTTP byte-range requests and seek near beginning/middle/end,
- interrupted transfer and resume,
- multiple viewers,
- and a low-end Android device.

Do not create the Telegram bot or configure production storage until the public-delivery decision is approved.


## No-R2 investigation update — 2026-12-20

- Cloudflare Worker + standard Telegram Bot API remains insufficient for large-file anonymous delivery: the documented Bot API download route is limited to 20 MB.
- A Cloudflare Tunnel from the owner's Android phone is not a valid public video-delivery workaround. Cloudflare explicitly subjects public-hostname Tunnel traffic to its video/large-file delivery restriction; video delivery is permitted through specific paid products such as Stream or Enterprise Stream Delivery. Do not route public playback through a Worker or public Tunnel to evade this restriction.
- A Termux tunnel binary or Android wrapper may make a local service reachable, but does not change Cloudflare's service terms, phone uptime, battery, bandwidth or concurrency constraints.
- A private network route is not an anonymous public viewer route and therefore does not satisfy the product requirement.
- Consequently, under the simultaneous constraints of anonymous viewers, Telegram-only media storage, no R2, no paid video delivery, and no always-on external origin, there is currently no proven architecture for public large-file playback. Keep the catalog and quality metadata integration moving, but do not expose fake playable links or claim public streaming.
- Revisit only if a compliant external origin/delivery option is explicitly approved, or if the product requirement changes to authenticated Telegram viewers / owner-device-only playback.
