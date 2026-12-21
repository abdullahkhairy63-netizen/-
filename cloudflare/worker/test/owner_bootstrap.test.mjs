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
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        if (sql.startsWith("INSERT INTO audit_events")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        throw new Error("Unexpected SQL: " + sql);
      },
      batch: async statements => {
        batchCalls += 1;
        assert.equal(statements.length, 2);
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
      storage_chat_id: "-1001234567890",
      storage_invite_link: "https://t.me/+privateInviteHash"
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

test("owner setup remains available when webhook configuration is absent", async () => {
  const env = makeEnv();
  env.TELEGRAM_WEBHOOK_URL = "";
  env.TELEGRAM_WEBHOOK_SECRET = "";
  const response = await worker.fetch(new Request(base + "/v1/setup/status"), env);
  assert.equal(response.status, 200);
  const payload = await response.json();
  assert.equal(payload.owner_setup_available, true);
  assert.equal(payload.telegram_webhook_ready, false);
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


test("owner setup can be retried on the same saved channel after the bot becomes an administrator", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  let botIsAdmin = false;
  globalThis.fetch = async (url, init = {}) => {
    const method = String(url).split("/").pop();
    const payload = init.body ? JSON.parse(init.body) : {};
    let result;
    if (method === "getChat") result = { type: "channel" };
    else if (method === "getMe") result = { id: 777000, username: "test_storage_bot", is_bot: true };
    else if (method === "getChatMember") {
      result = Number(payload.user_id) === 123456789
        ? { status: "creator" }
        : { status: botIsAdmin ? "administrator" : "member" };
    } else if (method === "setWebhook") result = true;
    else throw new Error("Unexpected Telegram API method: " + method);
    return new Response(JSON.stringify({ ok: true, result }), { status: 200 });
  };
  try {
    const first = await worker.fetch(ownerRequest(), env);
    assert.equal(first.status, 403);
    assert.deepEqual(await first.json(), { error: "telegram_channel_ownership_not_verified" });
    assert.equal(env.batchCalls, 0);

    // Owner adds the bot as administrator; the app retries with its persisted channel metadata.
    botIsAdmin = true;
    const second = await worker.fetch(ownerRequest(), env);
    assert.equal(second.status, 201);
    assert.deepEqual(await second.json(), { ok: true, message: "owner_initialized", bot_activation: "pending" });
    assert.equal(env.batchCalls, 1);
  } finally {
    globalThis.fetch = originalFetch;
  }
});


test("owner setup still succeeds if secondary audit logging fails", async () => {
  const env = makeEnv();
  const originalPrepare = env.DB.prepare.bind(env.DB);
  env.DB.prepare = sql => {
    if (sql.startsWith("INSERT INTO audit_events")) {
      return { bind: () => ({ run: async () => { throw new Error("audit table temporarily unavailable"); } }) };
    }
    return originalPrepare(sql);
  };
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url, init = {}) => {
    const method = String(url).split("/").pop();
    const payload = init.body ? JSON.parse(init.body) : {};
    let result;
    if (method === "getChat") result = { type: "channel" };
    else if (method === "getMe") result = { id: 777000, username: "test_storage_bot", is_bot: true };
    else if (method === "getChatMember") {
      result = Number(payload.user_id) === 123456789
        ? { status: "creator" }
        : { status: "administrator" };
    } else throw new Error("Unexpected Telegram API method: " + method);
    return new Response(JSON.stringify({ ok: true, result }), { status: 200 });
  };
  try {
    const response = await worker.fetch(ownerRequest(), env);
    assert.equal(response.status, 201);
    assert.equal((await response.json()).message, "owner_initialized");
    assert.equal(env.batchCalls, 1);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("owner registration returns immediately without waiting for webhook activation", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url, init = {}) => {
    const method = String(url).split("/").pop();
    const payload = init.body ? JSON.parse(init.body) : {};
    let result;
    if (method === "getChat") result = { type: "channel" };
    else if (method === "getMe") result = { id: 777000, username: "test_storage_bot", is_bot: true };
    else if (method === "getChatMember") {
      result = Number(payload.user_id) === 123456789
        ? { status: "creator" }
        : { status: "administrator" };
    } else if (method === "setWebhook") {
      return new Response(JSON.stringify({ ok: false, description: "temporary Telegram outage" }), { status: 502 });
    } else throw new Error("Unexpected Telegram API method: " + method);
    return new Response(JSON.stringify({ ok: true, result }), { status: 200 });
  };
  try {
    const response = await worker.fetch(ownerRequest(), env);
    assert.equal(response.status, 201);
    assert.deepEqual(await response.json(), {
      ok: true,
      message: "owner_initialized",
      bot_activation: "pending"
    });
    assert.equal(env.batchCalls, 1);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
