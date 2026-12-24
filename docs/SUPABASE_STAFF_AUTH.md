# Supabase staff authentication

This is the active staff identity and access path for the Flutter app. It replaces the legacy Cloudflare staff login/request/dashboard calls.

## Security model

- Supabase Auth owns passwords and sessions. The app never stores passwords and no password hash/plaintext is written to application tables.
- Staff usernames map internally to non-deliverable Auth identities under `@staff.detectiveconan.app`; no email delivery is required.
- `staff_accounts` and `staff_access_requests` have RLS enabled and no direct grants to `anon` or `authenticated`. Only the Edge Function's service role can read or mutate them.
- The app contains only the Supabase publishable key. The service-role key is never shipped to the app.
- The Edge Function validates the caller's Supabase Auth JWT and enforces roles on the server.
- Exactly one owner and at most one administrator are enforced by unique partial indexes. An administrator can list and activate/deactivate ordinary staff, but cannot view or change the owner/administrator account or appoint another administrator.
- New accounts are inactive until an authorized owner/administrator approves them. The account's own password is distinct from the shared team invitation password.

## Required Edge Function secrets

In Supabase Dashboard → Edge Functions → Secrets, set:

- `STAFF_SHARED_PASSWORD`: the private invitation phrase already shared with authorized staff. Do not put it in the APK or GitHub.
- `OWNER_BOOTSTRAP_SECRET`: a newly generated, one-time random secret (at least 32 random bytes). Keep it private and remove/rotate it after the first owner is created.

The Supabase platform supplies `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` to Edge Functions. Never copy the service-role key into Flutter or GitHub source.

## Deploy

Deploy `supabase/functions/staff-access/index.ts` as Edge Function `staff-access` with JWT gateway verification disabled. The function performs its own authentication: unauthenticated calls are allowed only for the shared-password-guarded staff request and one-time secret-guarded owner bootstrap actions; all dashboard operations require a valid Supabase Auth user token and an active staff row.

The repository's `supabase/config.toml` records this function setting.

## Create the first owner

After deploying the function and setting `OWNER_BOOTSTRAP_SECRET`, make one HTTPS POST to:

`https://bowimjcgqkdaxnsbnuca.supabase.co/functions/v1/staff-access`

Headers:
- `Content-Type: application/json`
- `apikey: <Supabase publishable key>`

Body (replace the placeholders locally; never post the secret or password in a chat or commit):

```json
{
  "action": "bootstrap",
  "bootstrap_secret": "<OWNER_BOOTSTRAP_SECRET>",
  "username": "<owner username>",
  "password": "<unique owner password, at least 12 characters>"
}
```

The bootstrap is one-time. The database prevents creating a second owner.

## Staff request and approval

The app's staff request screen collects:
1. A unique username.
2. A private account password (12–128 characters).
3. The shared team invitation password.

The function creates an inactive Supabase Auth user and a pending request. An owner/administrator approves it and assigns an allowed role. An administrator may assign editor, moderator or viewer; only the owner may assign the single administrator role. Passwords are never exposed to the dashboard.

## Current deployment boundary

The SQL schema and Edge Function source are committed on the feature branch, and the SQL migration has been applied. The `staff-access` function is deployed to Supabase, but `STAFF_SHARED_PASSWORD` and `OWNER_BOOTSTRAP_SECRET` have not been configured and no owner account has been created. The staff flow remains unavailable until those secrets are added and the first owner is bootstrapped.
