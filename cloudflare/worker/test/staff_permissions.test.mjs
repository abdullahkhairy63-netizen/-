import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const base = "https://teleconnect.example.workers.dev";
const secret = "test-session-secret";

function b64url(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

async function tokenFor(id, role, version = 0) {
  const payload = b64url(new TextEncoder().encode(JSON.stringify({
    sub: id, ver: version, iat: 1, exp: Math.floor(Date.now() / 1000) + 3600, jti: id
  })));
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  const signature = new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(payload)));
  return payload + "." + b64url(signature);
}

function envFor(user, overrides = {}) {
  return {
    SESSION_SECRET: secret,
    DB: {
      prepare(sql) {
        if (sql.startsWith("SELECT id, username, role, active, session_version FROM staff")) {
          return { bind: () => ({ first: async () => ({
            id: user.id, username: user.username, role: user.role, active: 1, session_version: 0
          }) }) };
        }
        if (sql.includes("FROM staff_requests WHERE status = 'pending'")) {
          return { all: async () => ({ results: [] }) };
        }
        if (sql.startsWith("SELECT id, username, role, active, created_at FROM staff")) {
          return { all: async () => ({ results: [] }) };
        }
        if (sql.startsWith("SELECT id, username, username_lower, password_hash")) {
          return { bind: () => ({ first: async () => ({
            id: "request-1", username: "editor_1", username_lower: "editor_1",
            password_hash: "hash", password_salt: "salt", status: "pending"
          }) }) };
        }
        if (sql.startsWith("INSERT INTO audit_events")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        if (sql.startsWith("UPDATE staff SET")) {
          return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
        }
        if (sql.startsWith("INSERT INTO staff (") || sql.startsWith("UPDATE staff_requests SET")) {
          return { sql, bind: () => ({ sql }) };
        }
        if (sql.startsWith("SELECT id, role FROM staff")) {
          return { bind: () => ({ first: async () => ({ id: "staff-1", role: "editor" }) }) };
        }
        throw new Error("Unexpected SQL: " + sql);
      },
      batch: async () => [{ meta: { changes: 1 } }, { meta: { changes: 1 } }]
    },
    ...overrides
  };
}

async function request(path, user, options = {}) {
  const token = await tokenFor(user.id, user.role);
  const init = {
    method: options.method || "GET",
    headers: { authorization: "Bearer " + token, ...(options.body ? { "content-type": "application/json" } : {}) },
    ...(options.body ? { body: JSON.stringify(options.body) } : {})
  };
  return worker.fetch(new Request(base + path, init), envFor(user));
}

test("administrator can read pending staff requests and staff list", async () => {
  const user = { id: "manager-1", username: "manager", role: "administrator" };
  const requests = await request("/v1/admin/staff-requests", user);
  const staff = await request("/v1/admin/staff", user);
  assert.equal(requests.status, 200);
  assert.equal(staff.status, 200);
});

test("administrator can approve staff but cannot appoint another administrator", async () => {
  const user = { id: "manager-1", username: "manager", role: "administrator" };
  const allowed = await request("/v1/admin/staff-requests/request-1/decision", user, {
    method: "POST", body: { approve: true, role: "editor" }
  });
  assert.equal(allowed.status, 200);

  const denied = await request("/v1/admin/staff-requests/request-1/decision", user, {
    method: "POST", body: { approve: true, role: "administrator" }
  });
  assert.equal(denied.status, 400);
});

test("administrator cannot change another administrator account", async () => {
  const user = { id: "manager-1", username: "manager", role: "administrator" };
  const env = envFor(user);
  env.DB.prepare = sql => {
    if (sql.startsWith("SELECT id, username, role, active, session_version FROM staff")) {
      return { bind: () => ({ first: async () => ({ ...user, active: 1, session_version: 0 }) }) };
    }
    if (sql.startsWith("SELECT id, role FROM staff")) {
      return { bind: () => ({ first: async () => ({ id: "manager-2", role: "administrator" }) }) };
    }
    throw new Error("Unexpected SQL: " + sql);
  };
  const token = await tokenFor(user.id, user.role);
  const response = await worker.fetch(new Request(base + "/v1/admin/staff/manager-2", {
    method: "PATCH",
    headers: { authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify({ active: false })
  }), env);
  assert.equal(response.status, 404);
});

test("editor cannot access staff administration", async () => {
  const user = { id: "editor-1", username: "editor", role: "editor" };
  const response = await request("/v1/admin/staff-requests", user);
  assert.equal(response.status, 403);
});

test("staff applications reject client-supplied Telegram IDs without a verified bot challenge", async () => {
  const user = { id: "public-client", username: "public", role: "viewer" };
  const env = envFor(user);
  let insertedRequest = false;
  env.DB.prepare = sql => {
    if (sql.startsWith("INSERT INTO login_attempts")) {
      return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
    }
    if (sql.startsWith("SELECT attempts FROM login_attempts")) {
      return { bind: () => ({ first: async () => ({ attempts: 1 }) }) };
    }
    if (sql.startsWith("DELETE FROM login_attempts")) {
      return { bind: () => ({ run: async () => ({ meta: { changes: 1 } }) }) };
    }
    if (sql.startsWith("INSERT INTO staff_requests")) insertedRequest = true;
    throw new Error("Unexpected SQL: " + sql);
  };
  const response = await worker.fetch(new Request(base + "/v1/staff-requests", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      username: "new_editor",
      password: "long-enough-password",
      telegram_user_id: "123456789"
    })
  }), env);
  assert.equal(response.status, 400);
  assert.deepEqual(await response.json(), { error: "telegram_identity_verification_required" });
  assert.equal(insertedRequest, false);
});
