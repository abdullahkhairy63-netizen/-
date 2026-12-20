# TeleConnect Cloudflare deployment checklist

Status: preparation only. Nothing in this checklist has been deployed or applied to the user's Cloudflare account.

## Resources
- One Cloudflare Worker named `teleconnect-api`.
- One D1 database named `teleconnect-db`.
- No R2 bucket, paid Worker plan, VPS or paid external service is required for this initial backend design.

## Before deployment
1. Create the D1 database `teleconnect-db` in Cloudflare.
2. Copy its database ID into `cloudflare/worker/wrangler.toml` in place of the placeholder.
3. Set the Worker variables:
   - `ALLOWED_ORIGINS`: exact HTTPS origins for the admin website, if one is used.
   - `TELEGRAM_STORAGE_CHAT_ID`: leave empty until the private channel is prepared.
   - `TELEGRAM_WEBHOOK_URL`: leave empty until the Worker has its final deployed URL.
4. Add Worker secrets using the Cloudflare dashboard or Wrangler:
   - `SESSION_SECRET`: a new high-entropy random secret (32+ random bytes).
   - `BOOTSTRAP_TOKEN`: a separate one-time owner-initialization secret.
5. Review the final migration list and run local/CI checks.
6. Apply D1 migrations remotely only after explicit approval.
7. Deploy the Worker only after explicit approval.
8. Verify `GET /health` and the public catalog endpoints.

## Owner initialization
- Send `POST /v1/setup/owner` with the `x-bootstrap-token` header and JSON containing the chosen owner username/password.
- Owner password must meet the Worker validation rules (minimum 12 characters).
- Once the owner is initialized, remove the `BOOTSTRAP_TOKEN` secret from the Worker.
- Keep `SESSION_SECRET` configured; rotating it invalidates all staff sessions.

## Telegram setup gate
Do not create/configure the bot until the Worker is deployed and the user is explicitly asked to proceed. Then follow [Telegram bot setup](TELEGRAM_BOT_SETUP.md):
- Set `TELEGRAM_BOT_TOKEN` and `TELEGRAM_WEBHOOK_SECRET` as Worker secrets.
- Set `TELEGRAM_STORAGE_CHAT_ID` and `TELEGRAM_WEBHOOK_URL` as Worker variables.
- Register the webhook through the owner-only endpoint.
- Verify the webhook status and a test upload.

## Safety
- Never put secrets in GitHub files, app source, issue comments or this chat.
- Do not run the existing manual deploy workflow as part of feature development.
- Do not overwrite the historical D1 migrations. Use only forward migrations.
- Do not change Firebase production settings or the existing main branch as part of this deployment.
