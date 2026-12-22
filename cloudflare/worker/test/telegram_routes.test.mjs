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

test("storage channel join requests are automatically approved only for the configured storage channel", async () => {
  const originalFetch = globalThis.fetch;
  const approved = [];
  globalThis.fetch = async (url, options = {}) => {
    const method = String(url).split("/").pop();
    if (method === "approveChatJoinRequest") approved.push(JSON.parse(options.body));
    return new Response(JSON.stringify({ ok: true, result: true }), { status: 200 });
  };
  const statements = [];
  const env = {
    TELEGRAM_BOT_TOKEN: "test-token",
    TELEGRAM_WEBHOOK_SECRET: "correct-secret",
    DB: {
      prepare(sql) {
        if (sql.startsWith("SELECT storage_chat_id")) {
          return { first: async () => ({ storage_chat_id: "-100123456" }) };
        }
        if (sql.startsWith("INSERT OR IGNORE INTO telegram_updates")) {
          return { bind: (...values) => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        if (sql.startsWith("UPDATE telegram_updates")) {
          return { bind: (...values) => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        throw new Error("Unexpected SQL: " + sql);
      }
    }
  };
  try {
    const request = new Request(webhookUrl, {
      method: "POST",
      headers: { "x-telegram-bot-api-secret-token": "correct-secret", "content-type": "application/json" },
      body: JSON.stringify({
        update_id: 9001,
        chat_join_request: {
          chat: { id: -100123456, type: "channel" },
          from: { id: 123456789 }
        }
      })
    });
    const response = await handleTelegramRoute(request, env);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { ok: true, approved: true });
    assert.deepEqual(approved, [{ chat_id: "-100123456", user_id: 123456789 }]);
  } finally {
    globalThis.fetch = originalFetch;
  }
});


test("owner attaches an approved queued Telegram upload to a compatible numbered slot", async () => {
  const requestId = "123e4567-e89b-12d3-a456-426614174000";
  const entryId = "223e4567-e89b-12d3-a456-426614174000";
  const url = "https://teleconnect.example.workers.dev/v1/admin/telegram/approved-requests/" + requestId + "/attach";
  const makeRequest = () => new Request(url, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ catalog_entry_id: entryId })
  });
  const forbidden = await handleTelegramRoute(makeRequest(), {}, { role: "editor" });
  assert.equal(forbidden.status, 403);

  const batchSql = [];
  const env = {
    DB: {
      prepare(sql) {
        return {
          sql,
          bind(...args) {
            return {
              sql,
              first: async () => {
                if (sql.includes("FROM upload_requests r JOIN catalog_items")) {
                  return { id: requestId, catalog_item_id: "parent-1", catalog_entry_id: null, content_type: "series" };
                }
                if (sql.includes("FROM telegram_upload_approvals")) return { upload_request_id: requestId };
                if (sql.includes("FROM catalog_entries")) {
                  return { id: entryId, catalog_item_id: "parent-1", entry_type: "episode", status: "draft" };
                }
                if (sql.includes("FROM media_assets")) return { id: "asset-1" };
                return null;
              },
              run: async () => ({ meta: { changes: 1 } })
            };
          }
        };
      },
      async batch(statements) {
        batchSql.push(...statements.map(statement => statement.sql));
        return [{ meta: { changes: 1 } }, { meta: { changes: 2 } }];
      }
    }
  };
  const response = await handleTelegramRoute(makeRequest(), env, { id: "owner-1", role: "owner" });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    upload_request_id: requestId,
    catalog_entry_id: entryId,
    status: "attached",
    media_assets_updated: 2
  });
  assert.match(batchSql[0], /UPDATE upload_requests SET catalog_entry_id/);
  assert.match(batchSql[1], /UPDATE media_assets SET catalog_entry_id/);
});

test("approved Telegram upload cannot be attached to a slot in another catalog", async () => {
  const requestId = "123e4567-e89b-12d3-a456-426614174000";
  const entryId = "223e4567-e89b-12d3-a456-426614174000";
  const request = new Request("https://teleconnect.example.workers.dev/v1/admin/telegram/approved-requests/" + requestId + "/attach", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ catalog_entry_id: entryId })
  });
  const env = {
    DB: {
      prepare(sql) {
        return {
          bind() {
            return { first: async () => {
              if (sql.includes("FROM upload_requests r JOIN catalog_items")) {
                return { id: requestId, catalog_item_id: "parent-1", catalog_entry_id: null, content_type: "series" };
              }
              if (sql.includes("FROM telegram_upload_approvals")) return { upload_request_id: requestId };
              if (sql.includes("FROM catalog_entries")) {
                return { id: entryId, catalog_item_id: "other-parent", entry_type: "episode", status: "draft" };
              }
              throw new Error("Unexpected query");
            } };
          }
        };
      }
    }
  };
  const response = await handleTelegramRoute(request, env, { id: "owner-1", role: "owner" });
  assert.equal(response.status, 409);
  assert.deepEqual(await response.json(), { error: "catalog_entry_type_mismatch" });
});
