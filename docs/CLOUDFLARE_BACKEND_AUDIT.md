# Existing Cloudflare Worker and repository audit

Date: 2026-12-20
Target: `feature/teleconnect-rebuild`
Scope: current Worker, D1 migrations, Flutter integration, and CI. No production deployment or Firebase mutation was performed.

## Current Worker: reusable foundations

The current Worker is a single `src/index.js` module and has only three D1 tables:
- `staff`: username, password hash/salt, role, active flag, session version, approval metadata.
- `staff_requests`: pending/approved/rejected requests and temporary password hash/salt.
- `login_attempts`: hashed IP and 15-minute attempt window.

Existing endpoints:
- `GET /health`
- `POST /v1/setup/owner`
- `POST /v1/auth/login`
- `GET /v1/auth/me`
- `POST /v1/staff-requests`
- `GET /v1/admin/staff-requests`
- `POST /v1/admin/staff-requests/:id/decision`
- `GET /v1/admin/staff`
- `PATCH /v1/admin/staff/:id`

Positive foundations:
- PBKDF2-HMAC-SHA256 password hashing with per-user random salts.
- HMAC-SHA256 bearer token signatures and 8-hour expiry.
- Active-account and session-version checks on authenticated requests.
- Server-side role checks, owner-only staff management, and IP-window rate limiting.
- Rejected request password hashes are cleared.
- D1 queries use prepared statements and bounded result sizes.

## Required repairs before reuse

1. **Bootstrap rate limiting:** owner setup currently relies on the bootstrap secret but has no attempt counter or explicit request-size/IP throttling specific to bootstrap.
2. **Rate-limit storage growth:** old `login_attempts` windows are indexed but never pruned; add bounded cleanup.
3. **Staff credentials:** fixed on the feature branch. New applicants choose their own password, the Worker stores a salted PBKDF2 hash, and owner approval creates an individual staff login. The historical shared-password flag remains only for legacy row compatibility.
4. **CORS:** responses to disallowed origins omit allow-origin, which is acceptable for browsers, but non-browser clients are not origin-protected. CORS is not authentication. Keep server-side auth mandatory.
5. **Role granularity:** current capabilities cover only staff, catalog, news, comments and dashboard. Add explicit content, media-upload, media-confirm, bot-configuration, storage-configuration and audit permissions.
6. **Audit trail:** added in migration 0003; staff, catalog and upload workflow actions are now written to append-only audit_events.
7. **Content API:** public catalog, item detail, staff catalog creation, entries, upload requests, media quality correction and publish/cancel routes are now present. Media player-source delivery and download APIs remain unimplemented.
8. **Bot webhook absent:** no Telegram webhook secret validation, update de-duplication, channel/chat allowlist, or reply-to-request correlation exists.
9. **Request validation:** add strict per-route schemas, maximum lengths, content-type enforcement, idempotency keys and consistent error handling before exposing new routes.
10. **Owner protection:** current owner row is protected from staff patching, but multi-owner policy and owner recovery need an explicit decision before implementation.

## D1 migration review

- `0001_initial.sql` creates only staff, staff_requests, login_attempts and their indexes.
- `0002_shared_staff_password.sql` adds the `shared_password` flag.
- Both migrations are simple SQLite DDL and are applied in order by the existing CI's in-memory SQLite check.
- No content, Telegram update, upload request, media variant, publication, playback progress, download, or audit tables exist.
- Existing migration history must remain intact. Add forward-only migrations; do not rewrite applied migrations.

## Client and CI findings

- Flutter's `CloudflareApiClient` currently targets only staff auth/requests/listing/decision/activation.
- `StaffRequestRepository` and `AdminContentRepository` still use Firebase/Firestore. They are legacy client paths and must not be treated as the new authoritative TeleConnect backend.
- Existing Worker CI runs syntax validation and applies D1 SQL migrations to an ephemeral SQLite database. It currently triggers on main pushes and pull requests, not feature-branch pushes.
- Existing Cloudflare deploy workflow is manual and deploys the Worker after applying remote migrations. Do not run it for this rebuild.
- Existing Android CI is Flutter-based and generates the Android project dynamically. Keep it untouched until a native Android build is ready.
- `wrangler.toml` still names the service `little-detective-api` and contains a placeholder D1 database ID. Do not deploy or assume it is configured.

## Keep / extend / retire

| Area | Decision | Reason |
|---|---|---|
| Password hashing and signed sessions | Keep after security review | Useful server-side foundation |
| Staff RBAC | Extend | Add content/media/bot/storage/audit capabilities |
| Staff request flow | Replace | Current shared-password model is not the approved final design |
| D1 existing migrations | Keep immutable | Migration history |
| Login attempt table | Keep + prune | Prevent unbounded growth |
| Firebase staff/content repositories | Retire from new app path | D1/Worker becomes the planned source of truth |
| Legacy episode routing APIs/models | Retire from new product path | User explicitly ended old routing system |
| Worker single-file routing | Refactor | Separate auth, catalog, uploads, Telegram webhook and audit modules |
| Manual deploy workflow | Keep disabled/manual | No deployment without owner approval |
| Flutter Android CI | Keep temporarily | Do not break old build before native scaffold works |

## Next implementation gates

1. Add an audit-events migration and a modular Worker route structure.
2. Define D1 schemas for catalog, media variants, upload requests, Telegram updates, publication and watch progress.
3. Implement bot webhook verification, replay protection and channel allowlisting only after a bot is created.
4. Build a native Android shell and player spike separately from the old Flutter tree.
5. Prove the Telegram Bot API → private-channel message → bot approval → public catalog metadata → each viewer's own TDLib session → loopback player path with test media. Cloudflare must never proxy video bytes or depend on the owner's device.
6. Run Worker syntax, migration, authorization and integration tests. No remote deploy yet.
