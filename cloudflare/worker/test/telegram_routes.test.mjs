import test from "node:test";
import assert from "node:assert/strict";
import { handleTelegramRoute } from "../src/telegram_routes.js";

const webhookUrl = "https://teleconnect.example.workers.dev/v1/telegram/webhook";

test("Telegram webhook refuses requests when secrets are not configured", async () => {
  const request = new Request(webhookUrl, { method: "POST", body: "{}" });
  const response = await handleTelegramRoute(request, {});
  assert.equal(response.status, 503);
  assert.deepEqual(await response.json(), { error: "telegram_not_configured" });
});

test("Telegram webhook rejects an invalid secret header", async () => {
  const request = new Request(webhookUrl, {
    method: "POST",
    headers: { "x-telegram-bot-api-secret-token": "wrong-secret" },
    body: "{}"
  });
  const env = {
    TELEGRAM_BOT_TOKEN: "test-token",
    TELEGRAM_WEBHOOK_SECRET: "correct-secret",
    TELEGRAM_STORAGE_CHAT_ID: "-100123"
  };
  const response = await handleTelegramRoute(request, env);
  assert.equal(response.status, 401);
  assert.deepEqual(await response.json(), { error: "unauthorized" });
});

test("Telegram webhook rejects malformed JSON after secret validation", async () => {
  const request = new Request(webhookUrl, {
    method: "POST",
    headers: { "x-telegram-bot-api-secret-token": "correct-secret" },
    body: "{not-json"
  });
  const env = {
    TELEGRAM_BOT_TOKEN: "test-token",
    TELEGRAM_WEBHOOK_SECRET: "correct-secret",
    TELEGRAM_STORAGE_CHAT_ID: "-100123"
  };
  const response = await handleTelegramRoute(request, env);
  assert.equal(response.status, 400);
  assert.deepEqual(await response.json(), { error: "invalid_json" });
});

test("Telegram webhook management is owner-only", async () => {
  const request = new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/status");
  const response = await handleTelegramRoute(request, {}, { role: "editor" });
  assert.equal(response.status, 403);
  assert.deepEqual(await response.json(), { error: "forbidden" });
});

test("approved Telegram pull queue is owner-only", async () => {
  const request = new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/approved-requests");
  const forbidden = await handleTelegramRoute(request, {}, { role: "administrator" });
  assert.equal(forbidden.status, 403);
  assert.deepEqual(await forbidden.json(), { error: "forbidden" });

  const env = {
    DB: {
      prepare(sql) {
        assert.match(sql, /telegram_upload_approvals/);
        assert.match(sql, /ingestion_status = 'queued'/);
        return { all: async () => ({ results: [] }) };
      }
    }
  };
  const allowed = await handleTelegramRoute(request, env, { role: "owner" });
  assert.equal(allowed.status, 200);
  assert.deepEqual(await allowed.json(), { items: [] });
});

test("import acknowledgment is owner-only and does not mark an asset public-ready", async () => {
  const assetId = "123e4567-e89b-12d3-a456-426614174000";
  const url = "https://teleconnect.example.workers.dev/v1/admin/telegram/media/" + assetId + "/imported";
  const payload = { file_size_bytes: 4096, sha256: "a".repeat(64) };
  const request = () => new Request(url, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload)
  });
  const forbidden = await handleTelegramRoute(request(), {}, { role: "administrator" });
  assert.equal(forbidden.status, 403);

  let updateSql = "";
  const env = {
    DB: {
      prepare(sql) {
        if (sql.startsWith("SELECT id, status, ingestion_status")) {
          return { bind: () => ({ first: async () => ({
            id: assetId, status: "pending", ingestion_status: "queued", file_size_bytes: 4096
          }) }) };
        }
        updateSql = sql;
        return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
      }
    }
  };
  const accepted = await handleTelegramRoute(request(), env, { role: "owner" });
  assert.equal(accepted.status, 200);
  assert.deepEqual(await accepted.json(), {
    id: assetId, ingestion_status: "imported", public_ready: false
  });
  assert.match(updateSql, /ingestion_status = 'imported'/);
  assert.match(updateSql, /status = 'pending'/);
});
