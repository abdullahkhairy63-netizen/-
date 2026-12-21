# Feature Gap Plan — Conan Little Detective

Date: 2026-12-21
Branch: feature/teleconnect-rebuild

This plan reconciles the approved product flow with the current repository. It is not a claim that the items below are already implemented or deployed.

## Keep and reuse
- Existing singleton `platform_owner` D1 record and server-side single-owner enforcement.
- Existing Telegram TDLib login and private storage-channel creation/join capabilities.
- Existing staff request, login, approval, role assignment, and active/inactive controls.
- Existing Telegram webhook upload-request correlation, media approval records, catalog API, quality metadata, and player.
- Existing Conan catalog sections and visual identity.

## Required product flow

### First installation / owner bootstrap
1. On a fresh installation, fetch server setup status.
2. If no owner exists, show the first-owner path. The owner signs in with Telegram, creates the private storage channel through TDLib, adds the configured bot with only required permissions, and chooses owner username/password.
3. Server validates the Telegram identity and actual channel creator/bot membership; never trust a client-submitted Telegram ID alone.
4. Create the owner and storage binding atomically. Enforce exactly one owner in D1. Once created, every installation shows only Viewer and Staff options; no public owner re-registration route.
5. Owner creation must not wait for webhook availability. Bot activation is a separate, retryable server operation.

### Viewer registration
- Add an explicit Viewer entry option, separate from staff.
- Reuse the existing Telegram sign-in and private-channel join flow.
- Do not send Telegram phone, login code, 2FA password, or TDLib session/database to Cloudflare.
- Keep viewer account/session material local unless a clearly specified server feature requires a minimal Telegram user identifier.
- The public catalogue can remain browseable, but any requested account registration must be clear and consistent across screens.

### Staff / moderator registration
- Add explicit Staff entry option.
- Require Telegram identity proof via the existing TDLib flow, plus username/password for the staff application account.
- Store the Telegram user ID with the pending request and bind it to the approved staff record.
- Owner (or the single delegated manager within permission limits) reviews requests. Manager cannot create another manager or change owner settings.
- On approval, issue staff access; on rejection, keep account inactive and expose a clear status.
- Add duplicate Telegram identity and username protections, rate limits, and audit events.

### Content publishing
- Reuse current upload request + Telegram bot correlation workflow.
- Complete the app-side publishing UI: choose existing series/catalog entry, season/episode number, request one or up to three quality variants, add notes, submit.
- Staff uploads media as a direct reply to the bot's request in the private storage channel. The backend correlates exact request/message IDs.
- Approval is not publication/readiness. Only validated/indexed approved media and explicitly published catalogue entries are visible to viewers.
- Preserve existing media when replacing a quality until the replacement is verified and ready.
- Test episode, movie, special, manga, and news workflows separately; do not claim all are supported merely because the generic schema exists.

### Conan episode routing — remotely managed, never hardcoded in the APK
- Keep the initial legacy cutoff at episode 1122 as a D1 setting, not a constant in Android code.
- Episodes at or below the current cutoff use individually managed Telegram bot deep links. Owner/authorized catalog staff can add, replace, or clear each link.
- Episodes above the cutoff use an administrator-managed direct HTTPS video source or the existing approved Telegram-media quality flow, played inside the app.
- Changing the cutoff is a server-side setting and immediately changes which route the public catalogue exposes.
- The API must not expose a legacy link as the active route above the cutoff, or an external source as the active route below it.
- An idempotent admin bootstrap action creates any missing published episode-number slots from 1 through the current cutoff, so legacy routing does not depend on manually creating 1,122 rows.
- Public episode listing supports up to 100 rows per page with numeric episode ordering; the Android client follows cursors to load the complete configured catalogue.
- External playback accepts direct HTTPS media URLs only; DRM, login-gated pages, and ordinary watch-page URLs are not guaranteed to play in the embedded player.

### Rewarded advertising — provider-ready, remotely configurable
- Add remote configuration fields: enabled, provider, placement/ad-unit identifiers, frequency policy, minimum completion behavior, and fallback policy.
- Add a provider adapter interface in the app. Do not claim ads can work with a future provider unless its SDK/adapter is already integrated.
- For each episode entry, request a rewarded ad before playback according to the configured policy; grant playback only after the provider reports a completed reward callback.
- For a second episode, apply the configured repeat policy (default: one completed rewarded ad per episode start).
- If ads are disabled or provider credentials are not configured, continue playback without blocking.
- Provide owner controls to enable/disable and configure the already-integrated provider without an APK update. Switching to a provider requiring a new SDK may require an APK update.
- Respect child-directed/age-appropriate ad settings, consent, privacy, and provider policies. Do not add tracking or collect sensitive viewer data by default.

## Implementation order
1. Inspect and document current screens, API contracts, D1 schema, and CI status.
2. Add migrations/API contracts for viewer identity (only if required), Telegram-bound staff requests, owner bootstrap state, and remote ad configuration.
3. Implement first-run role selection and owner bootstrap UX while preserving Telegram proof and server-side singleton lock.
4. Implement viewer/staff registration flows and approval status.
5. Finish app-side publishing UI against existing catalog/upload APIs.
6. Add provider-neutral rewarded-ad adapter and remote configuration; integrate only a selected SDK after provider is chosen.
7. Add Worker and Android tests, then run CI and inspect logs.
8. Deploy Worker and apply D1 migrations only after explicit release approval; build and device-test a signed Release APK.

## Release gates
- No second owner can be created through UI or direct API.
- A new installation after owner initialization never sees owner setup.
- Owner login/registration does not fail solely because Telegram webhook is unavailable.
- Viewer Telegram sessions remain local.
- Staff approval is server-enforced and Telegram identity-bound.
- Bot commands work independently of app foreground state after webhook registration.
- Upload approval does not publish unverified media.
- The 1122 legacy cutoff is remote D1 configuration; links are editable per episode and post-cutoff direct HTTPS sources play in-app.
- Rewarded-ad completion is validated by the SDK callback; disabling ads never blocks playback.
- CI passes and real-device tests pass before release claims.

## Not configured / not assumed
- No ad network/provider has been selected or credentials supplied.
- No production Worker deployment, remote D1 migration, bot token, webhook secret, Telegram API credentials, or owner session is assumed to be configured by this plan.
