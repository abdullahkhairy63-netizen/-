# Content workflow migration

Scope: content management only. Existing owner/staff login and bot integration remain in place until separately migrated. No production deployment or release is implied.

## SPEC
- Preserve numbered episode slots 1–1225+ and manga chapters 1–1000+; empty slots are not published content.
- News and episodes arrive through the designated Telegram bot workflow, not manually authored in the admin panel. News is read in the viewer app only after approval and publication.
- Correlate each submission with its exact requested item. Keep submitted, approved, verified and published states distinct. Approval alone does not publish or verify media.
- Preserve existing published media when a replacement is pending; activate replacement only after verification.
- Characters and quizzes use the existing Supabase tables; quizzes have four options and one correct answer.
- Viewer playback uses the viewer's own Telegram session and private channel access, not a media proxy or owner relay.
- Paginate content in batches of 20. Do not seed fake content.

## PLAN
1. Inventory current bot submission and approval records and catalog schemas.
2. Map content requests and their state transitions to Supabase records; preserve exact request-to-item correlation and idempotent retries.
3. Connect the bot's content submission and approval flow, then staff content screens; keep existing login integration separate.
4. Verify draft visibility, duplicate submissions, rejection, approval without publication, replacement, and published viewer results using test data.
5. Run Android debug CI and review results before claiming completion. Keep main, release and production deployment unchanged.

## Acceptance
- An unapproved or unpublished item never appears as playable or as published news.
- An approved item still needs the appropriate verification and explicit publication.
- A repeated bot update does not create duplicate content.
- Empty numbered slots remain visible without fake content.
- No test data is silently inserted into the live catalog.
- Real Telegram and device tests remain outstanding until actually performed.
