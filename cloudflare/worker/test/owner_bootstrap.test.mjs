import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const base = "https://teleconnect.example.workers.dev";
const secret = "test-session-secret";
const bootstrap = "one-time-test-bootstrap";

function makeEnv() {
  let batchCalls = 0;
  const env = {
    SESSION_SECRET: secret,
    BOOTSTRAP_TOKEN: bootstrap,
    TELEGRAM_BOT_TOKEN: "test-bot-token",
    TELEGRAM_BOT_USERNAME: "test_storage_bot",
    TELEGRAM_WEBHOOK_URL: "https://teleconnect.example.workers.dev/v1/telegram/webhook",
    TELEGRAM_WEBHOOK_SECRET: "test-webhook-secret",
    DB: {
      prepare(sql) {
        if (sql.startsWith("INSERT INTO login_attempts")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        if (sql.startsWith("SELECT attempts FROM login_attempts")) {
          return { bind: () => ({ first: async () => ({ attempts: 1 }) }) };
        }
        if (sql.startsWith("DELETE FROM login_attempts")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 0 } }) }) };
        }
        if (sql.startsWith("SELECT staff_id FROM platform_owner")) {
          return { first: async () => null };
        }
        if (sql.startsWith("SELECT id FROM staff WHERE role = 'owner'")) {
          return { first: async () => null };
        }
        if (sql.startsWith("INSERT INTO staff") || sql.startsWith("INSERT INTO platform_owner")) {
          return { bind: (...values) => ({ sql, values }) };
        }
        if (sql.startsWith("INSERT INTO audit_events")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        throw new Error("Unexpected SQL: " + sql);
      },
      batch: async statements => {
        batchCalls += 1;
        assert.equal(statements.length, 2);
        const ownerInsert = statements.find(statement => statement.sql?.startsWith("INSERT INTO platform_owner"));
        assert.ok(ownerInsert, "platform owner record must be created");
        assert.match(ownerInsert.sql, /storage_invite_is_join_request/);
        assert.equal(ownerInsert.values[3], "https://t.me/+approvalOnlyLink");
        return [{ meta: { changes: 1 } }, { meta: { changes: 1 } }];
      }
    },
    get batchCalls() { return batchCalls; }
  };
  return env;
}

function ownerRequest() {
  return new Request(base + "/v1/setup/owner", {
    method: "POST",
    headers: {
      "content-type": "application/json",
      "x-bootstrap-token": bootstrap
    },
    body: JSON.stringify({
      username: "platform_owner",
      password: "a-very-long-owner-password",
      telegram_user_id: "123456789",
      storage_chat_id: "-1001234567890"
    })
  });
}

test("first-owner setup status reports whether the one-time bootstrap is available", async () => {
  const env = makeEnv();
  const response = await worker.fetch(new Request(base + "/v1/setup/status"), env);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    owner_initialized: false,
    owner_setup_available: true,
    telegram_bot_username: "test_storage_bot",
    telegram_webhook_ready: true
  });
});

test("owner setup rejects a Telegram account that is not the channel creator", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async url => {
    const method = String(url).split("/").pop();
    const result = method === "getChat"
      ? { type: "channel" }
      : method === "getMe"
        ? { id: 777000, username: "test_storage_bot" }
        : String(url).endsWith("/getChatMember")
          ? (await globalThis.__testMemberResponse(url))
          : null;
    return new Response(JSON.stringify({ ok: true, result }), { status: 200 });
  };
  globalThis.__testMemberResponse = async url => {
    const response = await globalThis.__testMemberLookup(url);
    return response;
  };
  globalThis.__testMemberLookup = async url => {
    // The submitted owner is a normal member; the bot is an administrator.
    return String(url).includes("getChatMember")
      ? { status: "member" }
      : { status: "administrator" };
  };
  try {
    const response = await worker.fetch(ownerRequest(), env);
    const payload = await response.json();
    assert.equal(response.status, 403, JSON.stringify(payload));
    assert.deepEqual(payload, { error: "telegram_channel_ownership_not_verified" });
    assert.equal(env.batchCalls, 0);
  } finally {
    globalThis.fetch = originalFetch;
    delete globalThis.__testMemberResponse;
    delete globalThis.__testMemberLookup;
  }
});

test("owner setup refuses to proceed without the one-time bootstrap token", async () => {
  const env = makeEnv();
  env.BOOTSTRAP_TOKEN = "";
  const response = await worker.fetch(ownerRequest(), env);
  assert.equal(response.status, 404);
  assert.deepEqual(await response.json(), { error: "bootstrap_disabled" });
});


test("owner bootstrap creates and stores a Bot API join-request invite, never a client-supplied direct invite", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, options = {}) => {
    const method = String(url).split("/").pop();
    calls.push({ method, body: options.body ? JSON.parse(options.body) : {} });
    let result;
    if (method === "getChat") result = { type: "channel" };
    else if (method === "getMe") result = { id: 777000, username: "test_storage_bot" };
    else if (method === "getChatMember") {
      const payload = JSON.parse(options.body);
      result = payload.user_id === 123456789
        ? { status: "creator" }
        : { status: "administrator", can_invite_users: true };
    } else if (method === "createChatInviteLink") {
      assert.equal(JSON.parse(options.body).creates_join_request, true);
      result = { invite_link: "https://t.me/+approvalOnlyLink" };
    } else if (method === "setWebhook") result = true;
    else throw new Error("Unexpected Telegram Bot API method: " + method);
    return new Response(JSON.stringify({ ok: true, result }), { status: 200 });
  };
  try {
    const response = await worker.fetch(ownerRequest(), env);
    const payload = await response.json();
    assert.equal(response.status, 201, JSON.stringify(payload));
    assert.deepEqual(payload, { ok: true, message: "owner_initialized" });
    assert.ok(calls.some(call => call.method === "createChatInviteLink"));
    const webhookCall = calls.find(call => call.method === "setWebhook");\n    assert.ok(webhookCall.body.allowed_updates.includes("chat_join_request"));
    assert.equal(env.batchCalls, 1);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("public storage bootstrap refuses legacy invites that are not marked approval-gated", async () => {
  const env = makeEnv();
  env.DB.prepare = sql => ({
    first: async () => ({
      storage_chat_id: "-1001234567890",
      storage_invite_link: "https://t.me/+legacyDirectInvite",
      storage_invite_is_join_request: 0
    })
  });
  const response = await worker.fetch(new Request(base + "/v1/telegram/storage"), env);
  assert.equal(response.status, 503);
  assert.deepEqual(await response.json(), { error: "storage_invite_rotation_required" });
});

test("public storage bootstrap exposes only a join-request invite", async () => {
  const env = makeEnv();
  env.DB.prepare = sql => ({
    first: async () => ({
      storage_chat_id: "-1001234567890",
      storage_invite_link: "https://t.me/+approvalOnlyLink",
      storage_invite_is_join_request: 1
    })
  });
  const response = await worker.fetch(new Request(base + "/v1/telegram/storage"), env);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    chat_id: "-1001234567890",
    invite_link: "https://t.me/+approvalOnlyLink",
    requires_approval: false,
    auto_approve: true
  });
});
