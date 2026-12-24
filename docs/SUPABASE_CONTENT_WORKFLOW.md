# Supabase content workflow

Supabase is the active backend. This document supersedes the earlier Cloudflare and Telegram-approval workflow notes.

## Content request lifecycle

1. An active owner, administrator or editor chooses an existing episode/chapter slot or creates a standalone request for news, movie, special, OVA or event.
2. The `content-workflow` Edge Function validates the staff session, checks that the single storage channel and bot are verified, and sends the request message to that channel.
3. Only one upload request may be active. Staff upload files directly as channel posts; no reply-to-request message is required.
4. The Telegram webhook correlates uploads to the single active request, records the exact Telegram message IDs and actual file metadata, and deduplicates Telegram updates.
5. Staff press the request's **تم الرفع** button or send `/done`. The bot reports the number of received files and quality labels detected from captions/filenames.
6. The app exposes the request to authorized reviewers. The lifecycle is:
   - `ready_for_review`
   - `approved` or `rejected`
   - `verified`
   - `published`
7. Only publication creates approved catalog media references and makes the item visible to viewers.

## Content model

- Structural roots `conan-episodes` and `conan-manga` are catalog indexes, not sample content.
- Episode slots 1–1225 and manga chapter slots 1–1000 are represented by the numbered-slot UI. Empty slots display an empty-state message.
- Movies, specials, OVA, news and events are standalone catalog items.
- Quality labels and media sizes are derived only from actual uploaded Telegram messages.
- Supabase stores metadata and Telegram message coordinates; media bytes are read directly by each viewer's TDLib session.

## Security

- Only the publishable Supabase key is included in the Android app.
- Service-role key, bot token and bootstrap secret stay in Supabase Edge Function secrets.
- All workflow mutations run through authenticated Edge Functions and service-only RPCs.
- Public catalog tables use RLS and expose only published catalog rows and approved media references.
- Staff roles are checked server-side; a manager cannot appoint a second administrator or alter owner-only settings.

## Deployment status

The migration and Edge Function source files are committed but not deployed. The production Telegram webhook remains unchanged until an end-to-end test is approved.
