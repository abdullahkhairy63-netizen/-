# The Little Detective API (Cloudflare)

This Worker is the trusted backend for staff authentication and role enforcement. The Android app remains public/guest-first; visitors do not need accounts. Do not put secrets in Flutter, GitHub source, or Firestore documents.

## Free-first resources

- Cloudflare Workers (Workers Free plan).
- Cloudflare D1 (SQLite database).
- No R2, VPS, or third-party auth service is required for this phase.
- Published Workers Free allowances currently include 100,000 Worker requests/day and 10 ms CPU per invocation. D1 Free includes 5 million rows read/day, 100,000 rows written/day, and 5 GB total storage. Limits are shared at account level and can stop operations when exceeded.
- The PBKDF2 login/bootstrap path must be benchmarked on the deployed Free Worker. If CPU usage exceeds the 10 ms allowance, do not weaken password hashing silently; revise the auth design or obtain explicit approval before any paid-plan change.

## 1. Create the D1 database

From this directory, using Wrangler:

\`\`\`sh
npx wrangler d1 create little-detective-db
\`\`\`

Copy the returned database ID into \`wrangler.toml\` (replace the placeholder). Then apply the schema:

\`\`\`sh
npx wrangler d1 migrations apply little-detective-db --remote
\`\`\`

## 2. Configure secrets

Generate two independent high-entropy secrets locally (do not send them in chat or commit them):

\`\`\`sh
openssl rand -base64 48
openssl rand -base64 48
\`\`\`

Set them with Wrangler; use the first value for \`SESSION_SECRET\` and the second for \`BOOTSTRAP_TOKEN\`:

\`\`\`sh
npx wrangler secret put SESSION_SECRET\nnpx wrangler secret put BOOTSTRAP_TOKEN
\`\`\`

The bootstrap token is only for the one-time owner creation. After the owner is created, remove it:

\`\`\`sh
npx wrangler secret delete BOOTSTRAP_TOKEN
\`\`\`

## 3. Deploy

\`\`\`sh
npx wrangler deploy
\`\`\`

The API is not live until the Worker and D1 are created in the user's Cloudflare account and the migration is applied. This repository change does not deploy anything by itself.

## 4. Create the first owner

Send one HTTPS request from a trusted device. Keep the bootstrap token and owner password private:

\`\`\`sh
curl -X POST "https://YOUR-WORKER.workers.dev/v1/setup/owner" \\\n  -H "content-type: application/json" \\\n  -H "x-bootstrap-token: YOUR_BOOTSTRAP_TOKEN" \\\n  --data '{"username":"YOUR_OWNER_USERNAME","password":"A_LONG_UNIQUE_PASSWORD"}'
\`\`\`

The endpoint refuses to run after an owner exists. Delete \`BOOTSTRAP_TOKEN\` immediately after successful initialization.

## API

- \`GET /health\` — health check.
- \`POST /v1/setup/owner\` — one-time owner bootstrap (requires secret).
- \`POST /v1/auth/login\` — username/password login; returns an 8-hour Bearer token.
- \`GET /v1/auth/me\` — current account and role.
- \`POST /v1/staff-requests\` — public request with username and password (minimum 12 characters); grants no access.
- \`GET /v1/admin/staff-requests\` — authenticated staff with staff-read permission.
- \`POST /v1/admin/staff-requests/:id/decision\` — owner-only approval/rejection and role assignment.
- \`GET /v1/admin/staff\` — owner-only staff listing.
- \`PATCH /v1/admin/staff/:id\` — owner-only role/active changes; increments session version to revoke existing sessions.

## Security notes

- Passwords are never stored in plaintext; PBKDF2-HMAC-SHA256 with per-user random salt is used.
- Bearer tokens are HMAC-SHA256 signed, expire after 8 hours, and are checked against the current active staff row and session version.
- Disabling a staff account or changing its role revokes its existing tokens.
- Login attempts are rate-limited per hashed client IP and 15-minute window.
- Only the owner can approve requests, assign roles, or deactivate staff.
- Rejected request password hashes are cleared.
- Public requests never receive a session or role.
- Use HTTPS only. Never log passwords, tokens, request bodies, or secret values.

This is phase one. Catalog, episode routing, manga routing, news, comments, and notification APIs will move behind the Worker in later migrations. Keep existing Firestore data and rules unchanged until the replacement endpoints and Flutter client have passed tests.
