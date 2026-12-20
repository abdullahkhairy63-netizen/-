import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

function b64url(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

async function ownerToken(secret) {
  const payload = b64url(new TextEncoder().encode(JSON.stringify({
    sub: "owner-1", ver: 4, iat: Math.floor(Date.now() / 1000),
    exp: Math.floor(Date.now() / 1000) + 600, jti: "test-login"
  })));
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret), {
    name: "HMAC", hash: "SHA-256"
  }, false, ["sign"]);
  const signature = new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(payload)));
  return payload + "." + b64url(signature);
}

function ownerDb() {
  return {
    prepare(sql) {
      assert.match(sql, /SELECT id, username, role, active, session_version FROM staff/);
      return { bind: () => ({ first: async () => ({
        id: "owner-1", username: "owner", role: "owner", active: 1, session_version: 4
      }) }) };
    }
  };
}

test("owner login exchanges for a 30-day scoped relay-only token", async () => {
  const secret = "test-session-secret";
  const login = await ownerToken(secret);
  const response = await worker.fetch(new Request("https://api.example/v1/owner/stream-relay-ticket", {
    method: "POST",
    headers: { authorization: "Bearer " + login }
  }), { DB: ownerDb(), SESSION_SECRET: secret });
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.expires_in, 30 * 24 * 60 * 60);
  const payloadText = result.token.split(".")[0].replace(/-/g, "+").replace(/_/g, "/");
  const decoded = JSON.parse(atob(payloadText + "=".repeat((4 - payloadText.length % 4) % 4)));
  assert.equal(decoded.scope, "owner_stream");
  assert.equal(decoded.sub, "owner-1");
});

test("scoped relay ticket cannot access staff administration", async () => {
  const secret = "test-session-secret";
  const login = await ownerToken(secret);
  const issued = await worker.fetch(new Request("https://api.example/v1/owner/stream-relay-ticket", {
    method: "POST",
    headers: { authorization: "Bearer " + login }
  }), { DB: ownerDb(), SESSION_SECRET: secret });
  const ticket = (await issued.json()).token;
  const response = await worker.fetch(new Request("https://api.example/v1/admin/staff", {
    headers: { authorization: "Bearer " + ticket }
  }), { DB: ownerDb(), SESSION_SECRET: secret });
  assert.equal(response.status, 401);
  assert.deepEqual(await response.json(), { error: "unauthorized" });
});

test("anonymous media route passes only ready Telegram metadata to the relay and preserves Range", async () => {
  const assetId = "123e4567-e89b-12d3-a456-426614174000";
  let relayed;
  const env = {
    SESSION_SECRET: "test-session-secret",
    DB: {
      prepare(sql) {
        assert.match(sql, /COALESCE\(ingested_file_size_bytes, file_size_bytes\)/);
        return { bind: id => {
          assert.equal(id, assetId);
          return { first: async () => ({
            telegram_chat_id: "-100123", telegram_message_id: "456",
            file_name: "episode.mp4", mime_type: "video/mp4",
            size_bytes: 5000, status: "ready", ingestion_status: "imported"
          }) };
        } };
      }
    },
    STREAM_RELAY: {
      idFromName: name => name,
      get: () => ({
        fetch: async request => {
          relayed = request;
          return new Response("range-bytes", {
            status: 206,
            headers: { "content-range": "bytes 10-20/5000", "content-length": "11", "accept-ranges": "bytes" }
          });
        }
      })
    }
  };
  const response = await worker.fetch(new Request("https://api.example/v1/media/" + assetId + "/stream", {
    headers: { range: "bytes=10-20" }
  }), env);
  assert.equal(response.status, 206);
  assert.equal(response.headers.get("content-range"), "bytes 10-20/5000");
  assert.equal(relayed.headers.get("range"), "bytes=10-20");
  assert.equal(relayed.headers.get("x-media-chat-id"), "-100123");
  assert.equal(relayed.headers.get("x-media-message-id"), "456");
  assert.equal(await response.text(), "range-bytes");
});

test("anonymous media route refuses imported-but-unpublished media", async () => {
  const assetId = "123e4567-e89b-12d3-a456-426614174000";
  const env = {
    SESSION_SECRET: "test-session-secret",
    DB: {
      prepare: () => ({ bind: () => ({ first: async () => ({
        telegram_chat_id: "-100123", telegram_message_id: "456",
        size_bytes: 5000, status: "pending", ingestion_status: "imported"
      }) }) })
    },
    STREAM_RELAY: { idFromName: () => "owner", get: () => ({ fetch: async () => {
      throw new Error("unpublished media must never reach relay");
    }}) }
  };
  const response = await worker.fetch(new Request("https://api.example/v1/media/" + assetId + "/stream"), env);
  assert.equal(response.status, 404);
  assert.deepEqual(await response.json(), { error: "media_not_publicly_ready" });
});

test("scoped relay ticket is accepted only for the owner WebSocket route", async () => {
  const secret = "test-session-secret";
  const login = await ownerToken(secret);
  const issued = await worker.fetch(new Request("https://api.example/v1/owner/stream-relay-ticket", {
    method: "POST",
    headers: { authorization: "Bearer " + login }
  }), { DB: ownerDb(), SESSION_SECRET: secret });
  const ticket = (await issued.json()).token;
  let forwarded = false;
  const response = await worker.fetch(new Request("https://api.example/v1/owner/stream-relay", {
    headers: { authorization: "Bearer " + ticket, upgrade: "websocket" }
  }), {
    DB: ownerDb(),
    SESSION_SECRET: secret,
    STREAM_RELAY: {
      idFromName: name => name,
      get: () => ({ fetch: async request => {
        forwarded = request.url === "https://relay/owner" &&
          request.headers.get("authorization") === "Bearer " + ticket;
        return new Response("owner socket accepted");
      }})
    }
  });
  assert.equal(response.status, 200);
  assert.equal(forwarded, true);
});
