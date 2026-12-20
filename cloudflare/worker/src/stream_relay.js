const CHUNK_BYTES = 256 * 1024;
const MAX_IN_FLIGHT = 24;
const READ_TIMEOUT_MS = 45_000;
const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

function json(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS });
}

function uuidBytes(value) {
  const hex = value.replace(/-/g, "");
  return Uint8Array.from(hex.match(/.{2}/g), part => Number.parseInt(part, 16));
}

function parseRange(header, size) {
  if (!header) return { start: 0, end: size - 1, partial: false };
  if (!header.startsWith("bytes=") || header.includes(",")) return null;
  const spec = header.slice(6).trim();
  const match = /^(\d*)-(\d*)$/.exec(spec);
  if (!match || (!match[1] && !match[2])) return null;
  let start;
  let end;
  if (!match[1]) {
    const suffix = Number(match[2]);
    if (!Number.isSafeInteger(suffix) || suffix <= 0) return null;
    start = Math.max(0, size - suffix);
    end = size - 1;
  } else {
    start = Number(match[1]);
    end = match[2] ? Number(match[2]) : size - 1;
    if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start < 0 || start >= size || end < start) return null;
    end = Math.min(end, size - 1);
  }
  return { start, end, partial: true };
}

/**
 * One Durable Object owns the owner's outbound TDLib WebSocket and multiplexes
 * byte-range reads from anonymous viewers. Telegram credentials never enter
 * this object or a viewer response.
 */
export class TelegramStreamRelay {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.pending = new Map();
  }

  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/owner") return this.connectOwner(request);
    if (url.pathname === "/stream") return this.stream(request);
    return json({ error: "not_found" }, 404);
  }

  connectOwner(request) {
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
      return json({ error: "websocket_upgrade_required" }, 426);
    }
    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];
    for (const old of this.state.getWebSockets("owner")) {
      try { old.close(4001, "owner_session_replaced"); } catch {}
    }
    this.state.acceptWebSocket(server, ["owner"]);
    server.send(JSON.stringify({ type: "connected", protocol: 1 }));
    return new Response(null, { status: 101, webSocket: client });
  }

  webSocketMessage(socket, message) {
    if (typeof message === "string") {
      let packet;
      try { packet = JSON.parse(message); } catch { return; }
      if (packet?.type === "error" && typeof packet.request_id === "string") {
        const pending = this.pending.get(packet.request_id.replace(/-/g, ""));
        if (pending) {
          clearTimeout(pending.timer);
          this.pending.delete(packet.request_id.replace(/-/g, ""));
          pending.reject(new Error("owner_read_failed"));
        }
      }
      return;
    }
    const bytes = message instanceof ArrayBuffer
      ? new Uint8Array(message)
      : ArrayBuffer.isView(message)
        ? new Uint8Array(message.buffer, message.byteOffset, message.byteLength)
        : null;
    if (!bytes || bytes.byteLength < 16) return;
    const id = [...bytes.subarray(0, 16)].map(value => value.toString(16).padStart(2, "0")).join("");
    const pending = this.pending.get(id);
    if (!pending) return;
    clearTimeout(pending.timer);
    this.pending.delete(id);
    pending.resolve(bytes.slice(16));
  }

  webSocketClose() {
    this.failPending("owner_disconnected");
  }

  webSocketError() {
    this.failPending("owner_connection_error");
  }

  failPending(reason) {
    for (const [id, pending] of this.pending) {
      clearTimeout(pending.timer);
      pending.reject(new Error(reason));
      this.pending.delete(id);
    }
  }

  async readChunk(owner, media, offset, length) {
    if (this.pending.size >= MAX_IN_FLIGHT) throw new Error("relay_busy");
    const requestId = crypto.randomUUID().replace(/-/g, "");
    const id = requestId.replace(/(.{8})(.{4})(.{4})(.{4})(.{12})/, "$1-$2-$3-$4-$5");
    const result = new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(requestId);
        reject(new Error("owner_read_timeout"));
      }, READ_TIMEOUT_MS);
      this.pending.set(requestId, { resolve, reject, timer });
    });
    try {
      owner.send(JSON.stringify({
        type: "read",
        request_id: id,
        chat_id: media.chatId,
        message_id: media.messageId,
        offset,
        length
      }));
    } catch {
      const pending = this.pending.get(requestId);
      if (pending) {
        clearTimeout(pending.timer);
        this.pending.delete(requestId);
      }
      throw new Error("owner_disconnected");
    }
    const bytes = await result;
    if (bytes.byteLength > length) throw new Error("owner_invalid_chunk");
    return bytes;
  }

  async stream(request) {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response(null, { status: 405, headers: { allow: "GET, HEAD" } });
    }
    const media = {
      chatId: request.headers.get("x-media-chat-id"),
      messageId: request.headers.get("x-media-message-id"),
      size: Number(request.headers.get("x-media-size")),
      mime: request.headers.get("x-media-mime") || "application/octet-stream",
      name: request.headers.get("x-media-name") || "video"
    };
    if (!media.chatId || !media.messageId || !Number.isSafeInteger(media.size) || media.size <= 0) {
      return json({ error: "media_not_streamable" }, 409);
    }
    const range = parseRange(request.headers.get("range"), media.size);
    const baseHeaders = {
      "accept-ranges": "bytes",
      "content-type": media.mime,
      "cache-control": "private, no-store",
      "content-length": String(range ? range.end - range.start + 1 : media.size),
      "content-disposition": "inline; filename*=UTF-8''" + encodeURIComponent(media.name).replace(/['()*]/g, character => "%" + character.charCodeAt(0).toString(16).toUpperCase()),
      "x-content-type-options": "nosniff",
      "access-control-allow-origin": "*",
      "access-control-expose-headers": "Accept-Ranges, Content-Length, Content-Range"
    };
    if (!range) {
      return new Response(null, {
        status: 416,
        headers: { ...baseHeaders, "content-length": "0", "content-range": `bytes */${media.size}` }
      });
    }
    if (range.partial) baseHeaders["content-range"] = `bytes ${range.start}-${range.end}/${media.size}`;
    const status = range.partial ? 206 : 200;
    if (request.method === "HEAD") return new Response(null, { status, headers: baseHeaders });

    const owner = this.state.getWebSockets("owner").find(socket => socket.readyState === 1);
    if (!owner) return json({ error: "owner_stream_offline" }, 503);

    let position = range.start;
    const end = range.end;
    const object = this;
    const body = new ReadableStream({
      async pull(controller) {
        if (position > end) {
          controller.close();
          return;
        }
        try {
          const length = Math.min(CHUNK_BYTES, end - position + 1);
          const bytes = await object.readChunk(owner, media, position, length);
          if (!bytes.byteLength) {
            controller.close();
            return;
          }
          controller.enqueue(bytes);
          position += bytes.byteLength;
          if (bytes.byteLength < length || position > end) controller.close();
        } catch (error) {
          controller.error(error);
        }
      }
    });
    return new Response(body, { status, headers: baseHeaders });
  }
}
