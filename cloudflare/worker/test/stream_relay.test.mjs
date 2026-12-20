import test from "node:test";
import assert from "node:assert/strict";
import { TelegramStreamRelay } from "../src/stream_relay.js";

function makeRelay() {
  let relay;
  const socket = {
    readyState: 1,
    sent: [],
    send(value) {
      this.sent.push(value);
      const command = JSON.parse(value);
      const bytes = Uint8Array.from({ length: command.length }, (_, index) => (command.offset + index) % 251);
      const id = command.request_id.replace(/-/g, "");
      const prefix = Uint8Array.from(id.match(/.{2}/g), part => Number.parseInt(part, 16));
      const frame = new Uint8Array(prefix.length + bytes.length);
      frame.set(prefix);
      frame.set(bytes, prefix.length);
      queueMicrotask(() => relay.webSocketMessage(this, frame.buffer));
    },
    close() { this.readyState = 3; }
  };
  const state = {
    getWebSockets(tag) { return tag === "owner" ? [socket] : []; },
    acceptWebSocket() {}
  };
  relay = new TelegramStreamRelay(state, {});
  return { relay, socket };
}

const mediaHeaders = {
  "x-media-chat-id": "-100123",
  "x-media-message-id": "456",
  "x-media-size": "1000",
  "x-media-mime": "video/mp4",
  "x-media-name": "episode 1.mp4"
};

test("public relay streams only the requested byte range", async () => {
  const { relay, socket } = makeRelay();
  const response = await relay.fetch(new Request("https://relay/stream", {
    headers: { ...mediaHeaders, range: "bytes=100-355" }
  }));
  assert.equal(response.status, 206);
  assert.equal(response.headers.get("content-range"), "bytes 100-355/1000");
  assert.equal(response.headers.get("accept-ranges"), "bytes");
  const bytes = new Uint8Array(await response.arrayBuffer());
  assert.equal(bytes.length, 256);
  assert.equal(bytes[0], 100 % 251);
  assert.equal(bytes[255], 355 % 251);
  assert.equal(socket.sent.length, 1);
  const command = JSON.parse(socket.sent[0]);
  assert.equal(command.chat_id, "-100123");
  assert.equal(command.message_id, "456");
  assert.equal(command.offset, 100);
  assert.equal(command.length, 256);
});

test("relay supports suffix ranges and HEAD without reading Telegram", async () => {
  const { relay, socket } = makeRelay();
  const response = await relay.fetch(new Request("https://relay/stream", {
    method: "HEAD",
    headers: { ...mediaHeaders, range: "bytes=-50" }
  }));
  assert.equal(response.status, 206);
  assert.equal(response.headers.get("content-range"), "bytes 950-999/1000");
  assert.equal(response.headers.get("content-length"), "50");
  assert.equal(socket.sent.length, 0);
});

test("relay rejects invalid and multipart ranges", async () => {
  const { relay } = makeRelay();
  for (const range of ["bytes=1000-", "bytes=10-2", "bytes=0-1,4-5", "items=0-2"]) {
    const response = await relay.fetch(new Request("https://relay/stream", {
      headers: { ...mediaHeaders, range }
    }));
    assert.equal(response.status, 416, range);
    assert.equal(response.headers.get("content-range"), "bytes */1000");
  }
});

test("independent viewers can read concurrently without sharing response bytes", async () => {
  const { relay, socket } = makeRelay();
  const [first, second] = await Promise.all([
    relay.fetch(new Request("https://relay/stream", { headers: { ...mediaHeaders, range: "bytes=0-31" } })),
    relay.fetch(new Request("https://relay/stream", { headers: { ...mediaHeaders, range: "bytes=64-95" } }))
  ]);
  const [a, b] = await Promise.all([first.arrayBuffer(), second.arrayBuffer()]);
  assert.equal(new Uint8Array(a)[0], 0);
  assert.equal(new Uint8Array(b)[0], 64);
  assert.equal(socket.sent.length, 2);
  assert.equal(relay.pending.size, 0);
});

test("relay reports owner offline instead of exposing Telegram credentials", async () => {
  const relay = new TelegramStreamRelay({ getWebSockets: () => [] }, {});
  const response = await relay.fetch(new Request("https://relay/stream", { headers: mediaHeaders }));
  assert.equal(response.status, 503);
  assert.deepEqual(await response.json(), { error: "owner_stream_offline" });
});
