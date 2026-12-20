# The Little Detective API (Cloudflare)

This Worker is the trusted backend for staff authentication and role enforcement. The Android app remains public/guest-first; visitors do not need accounts. Do not put secrets in Flutter, GitHub source, or Firestore documents.

## Free-first resources

- Cloudflare Workers (Workers Free plan) and D1 (SQLite).
- No R2, VPS, or third-party auth service is required for this phase.
- Published Workers Free allowances currently include 100,000 Worker requests/day and 10 ms CPU per invocation. D1 Free includes 5 million rows read/day, 100,000 rows written/day, and 5 GB total storage. Limits are shared at account level and operations can fail after a limit is reached.
- The PBKDF2 owner login/bootstrap path must be benchmarked on the deployed Free Worker. If CPU usage exceeds the 10 ms allowance, do not weaken password hashing silently or enable a paid plan without approval.

## 1. Create the D1 database

From this directory, using Wrangler:

```sh
npx wrangler d1 create little-detective-db
```

Copy the returned database ID into `wrangler.toml` (replace the placeholder), then apply all migrations in order:

```sh
npx wrangler d1 migrations apply little-detective-db --remote
```

## 2. Configure Worker secrets

Generate a high-entropy value for the session signing secret and a separate strong team password. Do not send either value in chat or commit them.

Set these three Worker secrets:

```sh
npx wrangler secret put SESSION_SECRET
npx wrangler secret put BOOTSTRAP_TOKEN
npx wrangler secret put STAFF_SHARED_PASSWORD
```

- `SESSION_SECRET`: signs admin bearer sessions.
- `BOOTSTRAP_TOKEN`: one-time owner creation; delete it immediately after the owner is created.
- `STAFF_SHARED_PASSWORD`: the agreed shared password used by approved staff for both requests and login. It must be at least 12 characters.

The owner account uses its own unique password during one-time bootstrap. All approved staff accounts use the shared team password. This follows the agreed access flow, but a shared password means a leak affects every staff account; changing the Worker secret rotates the password for all staff accounts immediately.

Delete the bootstrap secret after owner creation:

```sh
npx wrangler secret delete BOOTSTRAP_TOKEN
```

## 3. Deploy

After creating the D1 database, replacing its ID in `wrangler.toml`, and setting Worker secrets, deploy:

```sh
npx wrangler deploy
```

The repository also contains a manual GitHub Actions deployment workflow. To use it, add repository Actions secrets named `CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID`. The API token should be scoped to the account and have Workers Scripts edit permission for this Worker plus D1 edit permission for the database. Create the Worker in the Cloudflare dashboard first if the token is scoped to an existing Worker. Then open GitHub Actions → Deploy Cloudflare API → Run workflow.

The API is not live until the Worker and D1 are created in the user's Cloudflare account, migrations are applied, and secrets are set. Repository changes do not deploy anything by themselves.

## 4. Create the first owner

Send one HTTPS request from a trusted device. Keep the bootstrap token and owner password private:

```sh
curl -X POST "https://YOUR-WORKER.workers.dev/v1/setup/owner" \
  -H "content-type: application/json" \
  -H "x-bootstrap-token: YOUR_BOOTSTRAP_TOKEN" \
  --data '{"username":"YOUR_OWNER_USERNAME","password":"A_LONG_UNIQUE_PASSWORD"}'
```

The endpoint refuses to run after an owner exists. Delete `BOOTSTRAP_TOKEN` immediately after successful initialization.

## API

- `GET /health` — health check.
- `POST /v1/setup/owner` — one-time owner bootstrap (requires secret).
- `POST /v1/auth/login` — owner/staff login; returns an 8-hour Bearer token.
- `GET /v1/auth/me` — current account and role.
- `POST /v1/staff-requests` — public request using username plus the shared team password; grants no access.
- `GET /v1/admin/staff-requests` — authenticated staff with staff-read permission.
- `POST /v1/admin/staff-requests/:id/decision` — owner-only approval/rejection and role assignment.
- `GET /v1/admin/staff` — owner-only staff listing.
- `PATCH /v1/admin/staff/:id` — owner-only role/active changes; increments session version to revoke existing sessions.

## Security notes

- Owner passwords are stored as PBKDF2-HMAC-SHA256 hashes with per-user random salts.
- The shared staff password is stored only as a Cloudflare Worker secret; the app and D1 do not contain it in plaintext.
- Bearer tokens are HMAC-SHA256 signed, expire after 8 hours, and are checked against the current active staff row and session version.
- Disabling a staff account or changing its role revokes its existing tokens.
- Login and public staff requests are rate-limited per hashed client IP and 15-minute window.
- Only the owner can approve/reject requests, assign roles, or deactivate staff.
- Rejected request password hashes are cleared.
- Public requests never receive a session or role.
- Use HTTPS only. Never log passwords, tokens, request bodies, or secret values.

This is phase one. Catalog, episode routing, manga routing, news, comments, and notification APIs will move behind the Worker in later migrations. Keep existing Firestore data and rules unchanged until the replacement endpoints and Flutter client have passed tests.
