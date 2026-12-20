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
        return { all: async () => ({ results: [] }) };
      }
    }
  };
  const allowed = await handleTelegramRoute(request, env, { role: "owner" });
  assert.equal(allowed.status, 200);
  assert.deepEqual(await allowed.json(), { items: [] });
});
