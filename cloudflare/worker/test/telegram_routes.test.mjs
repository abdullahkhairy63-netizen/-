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

test("owner indexes an approved Telegram message without requiring a local full-file hash", async () => {
  const assetId = "123e4567-e89b-12d3-a456-426614174000";
  const url = "https://teleconnect.example.workers.dev/v1/admin/telegram/media/" + assetId + "/indexed";
  const payload = { file_size_bytes: 4096, file_name: "episode.mp4", mime_type: "video/mp4" };
  const request = () => new Request(url, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload)
  });
  const forbidden = await handleTelegramRoute(request(), {}, { role: "administrator" });
  assert.equal(forbidden.status, 403);

  let batchedSql = [];
  const env = {
    DB: {
      prepare(sql) {
        if (sql.startsWith("SELECT id, catalog_item_id, catalog_entry_id")) {
          return { bind: () => ({ first: async () => ({
            id: assetId, catalog_item_id: "item-1", catalog_entry_id: "entry-1",
            quality_label: "720p", status: "pending", ingestion_status: "queued",
            file_size_bytes: 4096, replaces_media_asset_id: null
          }) }) };
        }
        if (sql.startsWith("UPDATE media_assets")) return { sql, bind: () => ({ sql }) };
        if (sql.startsWith("INSERT INTO audit_events")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        throw new Error("Unexpected SQL: " + sql);
      },
      batch: async statements => {
        batchedSql = statements.map(statement => statement.sql || "");
        return [{ meta: { changes: 1 } }];
      }
    }
  };
  const response = await handleTelegramRoute(request(), env, { id: "owner-1", role: "owner" });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    id: assetId, status: "ready", ingestion_status: "imported",
    public_ready: true, replacement_of: null
  });
  assert.match(batchedSql[0], /status = 'ready'/);
  assert.match(batchedSql[0], /ingested_sha256 = NULL/);
});

test("replacement indexing retires the old quality only after the new Telegram message is verified", async () => {
  const assetId = "123e4567-e89b-12d3-a456-426614174000";
  const oldId = "123e4567-e89b-12d3-a456-426614174001";
  const request = new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/media/" + assetId + "/indexed", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ file_size_bytes: 8192, file_name: "new.mp4", mime_type: "video/mp4" })
  });
  const sql = [];
  const env = {
    DB: {
      prepare(statement) {
        if (statement.startsWith("SELECT id, catalog_item_id, catalog_entry_id, quality_label, status FROM")) {
          return { bind: () => ({ first: async () => ({
            id: oldId, catalog_item_id: "item-1", catalog_entry_id: "entry-1",
            quality_label: "1080p", status: "ready"
          }) }) };
        }
        if (statement.startsWith("SELECT id, catalog_item_id, catalog_entry_id")) {
          return { bind: () => ({ first: async () => ({
            id: assetId, catalog_item_id: "item-1", catalog_entry_id: "entry-1",
            quality_label: "1080p", status: "pending", ingestion_status: "queued",
            file_size_bytes: 8192, replaces_media_asset_id: oldId
          }) }) };
        }
        if (statement.startsWith("UPDATE media_assets")) return { sql: statement, bind: () => ({ sql: statement }) };
        if (statement.startsWith("INSERT INTO audit_events")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        throw new Error("Unexpected SQL: " + statement);
      },
      batch: async statements => {
        sql.push(...statements.map(statement => statement.sql || ""));
        return [{ meta: { changes: 1 } }, { meta: { changes: 1 } }];
      }
    }
  };
  const response = await handleTelegramRoute(request, env, { id: "owner-1", role: "owner" });
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.public_ready, true);
  assert.equal(result.replacement_of, oldId);
  assert.match(sql[0], /status = 'replaced'/);
  assert.match(sql[1], /status = 'ready'/);
});

test("indexing rejects mismatched Telegram file size before changing readiness", async () => {
  const assetId = "123e4567-e89b-12d3-a456-426614174000";
  const request = new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/media/" + assetId + "/indexed", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ file_size_bytes: 4097, file_name: "episode.mp4", mime_type: "video/mp4" })
  });
  let batchCalled = false;
  const env = {
    DB: {
      prepare: () => ({ bind: () => ({ first: async () => ({
        id: assetId, catalog_item_id: "item-1", catalog_entry_id: "entry-1",
        quality_label: "720p", status: "pending", ingestion_status: "queued",
        file_size_bytes: 4096, replaces_media_asset_id: null
      }) }) }),
      batch: async () => { batchCalled = true; return []; }
    }
  };
  const response = await handleTelegramRoute(request, env, { id: "owner-1", role: "owner" });
  assert.equal(response.status, 409);
  assert.equal(batchCalled, false);
});

test("owner webhook status returns the private invite only to the authenticated owner", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async url => {
    const method = String(url).split("/").pop();
    const result = method === "getMe"
      ? { id: 42 }
      : method === "getChatMember"
        ? { status: "administrator" }
        : {
            url: "https://old-worker.example.workers.dev/v1/telegram/webhook",
            pending_update_count: 3,
            last_error_message: "wrong endpoint"
          };
    return new Response(JSON.stringify({ ok: true, result }), {
      status: 200, headers: { "content-type": "application/json" }
    });
  };
  try {
    const request = new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/status");
    const response = await handleTelegramRoute(request, {
      TELEGRAM_BOT_TOKEN: "test-token",
      TELEGRAM_WEBHOOK_URL: "https://teleconnect.example.workers.dev/v1/telegram/webhook",
      DB: {
        prepare(sql) {
          assert.match(sql, /FROM platform_owner/);
          return { first: async () => ({
            telegram_user_id: "123456789",
            storage_chat_id: "-100123456",
            created_at: "2026-12-20T00:00:00.000Z",
            storage_invite_link: "must-not-be-returned"
          }) };
        }
      }
    }, { role: "owner" });
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), {
      owner_channel_configured: true,
      owner_telegram_id: "123456789",
      storage_chat_id: "-100123456",
      owner_storage_invite_link: "must-not-be-returned",
      owner_created_at: "2026-12-20T00:00:00.000Z",
      bot_is_channel_admin: true,
      url_configured: true,
      webhook_matches_expected_url: false,
      pending_update_count: 3,
      last_error_date: null,
      last_error_message: "wrong endpoint"
    });
  } finally {
    globalThis.fetch = originalFetch;
  }
});


test("private /start command replies with the bot welcome and upload instructions", async () => {
  const originalFetch = globalThis.fetch;
  let sent = null;
  globalThis.fetch = async (url, options) => {
    assert.equal(String(url).endsWith("/sendMessage"), true);
    sent = JSON.parse(options.body);
    return new Response(JSON.stringify({ ok: true, result: { message_id: 77, chat: { id: 12345 } } }), { status: 200 });
  };
  const inserted = [];
  const env = {
    TELEGRAM_BOT_TOKEN: "test-token", TELEGRAM_WEBHOOK_SECRET: "correct-secret", TELEGRAM_STORAGE_CHAT_ID: "-100123",
    DB: { prepare(sql) { return { first: async () => null, bind(...args) { return {
      first: async () => null,
      run: async () => { if (sql.startsWith("INSERT OR IGNORE INTO telegram_updates")) inserted.push(args); return { meta: { changes: 1 } }; }
    }; } }; } }
  };
  try {
    const response = await handleTelegramRoute(new Request(webhookUrl, {
      method: "POST", headers: { "x-telegram-bot-api-secret-token": "correct-secret" },
      body: JSON.stringify({ update_id: 9001, message: { message_id: 1, text: "/start", chat: { id: 12345, type: "private" } } })
    }), env);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { ok: true, command_handled: true });
    assert.equal(inserted[0][1], "message");
    assert.equal(sent.chat_id, 12345);
    assert.match(sent.text, /أهلًا بك في بوت TeleConnect/);
    assert.match(sent.text, /ارفع الملف كرد مباشر/);
  } finally { globalThis.fetch = originalFetch; }
});

test("private /help responds and group /start is ignored", async () => {
  const originalFetch = globalThis.fetch;
  let sendCount = 0;
  globalThis.fetch = async () => { sendCount++; return new Response(JSON.stringify({ ok: true, result: { message_id: 78 } }), { status: 200 }); };
  const env = {
    TELEGRAM_BOT_TOKEN: "test-token", TELEGRAM_WEBHOOK_SECRET: "correct-secret", TELEGRAM_STORAGE_CHAT_ID: "-100123",
    DB: { prepare() { return { first: async () => null, bind: () => ({ first: async () => null, run: async () => ({ meta: { changes: 1 } }) }) }; } }
  };
  const send = update => handleTelegramRoute(new Request(webhookUrl, {
    method: "POST", headers: { "x-telegram-bot-api-secret-token": "correct-secret" }, body: JSON.stringify(update)
  }), env);
  try {
    const help = await send({ update_id: 9002, message: { message_id: 2, text: "/help@teleconnect_test_bot", chat: { id: 12345, type: "private" } } });
    assert.equal(help.status, 200);
    assert.equal((await help.json()).command_handled, true);
    assert.equal(sendCount, 1);
    const group = await send({ update_id: 9003, message: { message_id: 3, text: "/start", chat: { id: -12345, type: "group" } } });
    assert.equal(group.status, 200);
    assert.equal((await group.json()).ignored, true);
    assert.equal(sendCount, 1);
  } finally { globalThis.fetch = originalFetch; }
});

test("owner webhook registration subscribes to private messages and channel updates", async () => {
  const originalFetch = globalThis.fetch;
  let payload = null;
  globalThis.fetch = async (_url, options) => {
    payload = JSON.parse(options.body);
    return new Response(JSON.stringify({ ok: true, result: true }), { status: 200 });
  };
  try {
    const response = await handleTelegramRoute(new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/webhook/register", { method: "POST" }), {
      TELEGRAM_BOT_TOKEN: "test-token", TELEGRAM_WEBHOOK_SECRET: "webhook-secret", TELEGRAM_WEBHOOK_URL: webhookUrl
    }, { role: "owner" });
    assert.equal(response.status, 200);
    assert.deepEqual(payload.allowed_updates, ["message", "channel_post", "edited_channel_post", "callback_query"]);
  } finally { globalThis.fetch = originalFetch; }
});

test("private /start deep link verifies the Telegram identity for a staff request", async () => {
  const originalFetch = globalThis.fetch;
  const token = "abcdefghijklmnopqrstuv";
  let sent = null;
  let verifiedArgs = null;
  const challengeId = "challenge-1";
  globalThis.fetch = async (url, options) => {
    assert.equal(String(url).endsWith("/sendMessage"), true);
    sent = JSON.parse(options.body);
    return new Response(JSON.stringify({ ok: true, result: { message_id: 88 } }), { status: 200 });
  };
  const env = {
    TELEGRAM_BOT_TOKEN: "test-token",
    TELEGRAM_WEBHOOK_SECRET: "correct-secret",
    TELEGRAM_STORAGE_CHAT_ID: "-100123",
    DB: {
      prepare(sql) {
        if (sql.includes("FROM platform_owner")) return { first: async () => null };
        return {
          bind(...args) {
            if (sql.startsWith("INSERT OR IGNORE INTO telegram_updates")) {
              return { run: async () => ({ meta: { changes: 1 } }) };
            }
            if (sql.includes("FROM platform_owner")) {
              return { first: async () => null };
            }
            if (sql.startsWith("SELECT id, status, expires_at FROM telegram_identity_challenges")) {
              return { first: async () => ({ id: challengeId, status: "pending", expires_at: new Date(Date.now() + 60_000).toISOString() }) };
            }
            if (sql.startsWith("UPDATE telegram_identity_challenges SET status = 'verified'")) {
              verifiedArgs = args;
              return { run: async () => ({ meta: { changes: 1 } }) };
            }
            if (sql.startsWith("UPDATE telegram_updates SET processing_status")) {
              return { run: async () => ({ meta: { changes: 1 } }) };
            }
            throw new Error("Unexpected SQL: " + sql);
          }
        };
      }
    }
  };
  try {
    const response = await handleTelegramRoute(new Request(webhookUrl, {
      method: "POST",
      headers: { "x-telegram-bot-api-secret-token": "correct-secret" },
      body: JSON.stringify({
        update_id: 9010,
        message: {
          message_id: 10,
          text: "/start staff_" + token,
          from: { id: 123456789, username: "conan_staff" },
          chat: { id: 123456789, type: "private" }
        }
      })
    }), env);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { ok: true, command_handled: true });
    assert.equal(verifiedArgs[0], "123456789");
    assert.equal(verifiedArgs[1], "conan_staff");
    assert.equal(verifiedArgs[3], challengeId);
    assert.match(sent.text, /تم إثبات حساب Telegram بنجاح/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
