import { sendUploadRequestToTelegram } from "./telegram_routes.js";
const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store"
};
const PAGE_SIZE = 20;
const CONTENT_TYPES = new Set(["series", "movie", "special", "ova", "ona", "manga", "news", "post"]);
const ENTRY_TYPES = new Set(["season", "episode", "chapter", "part"]);
const QUALITY_PATTERN = /^[a-zA-Z0-9][a-zA-Z0-9 ._-]{0,23}$/;

function cors(request, env) {
  const origin = request.headers.get("origin");
  const allowed = (env.ALLOWED_ORIGINS || "").split(",").map(value => value.trim()).filter(Boolean);
  const headers = {
    vary: "Origin",
    "access-control-allow-methods": "GET,POST,PATCH,OPTIONS",
    "access-control-allow-headers": "Authorization,Content-Type"
  };
  if (origin && allowed.includes(origin)) headers["access-control-allow-origin"] = origin;
  return headers;
}

function reply(request, env, data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...JSON_HEADERS, ...cors(request, env) }
  });
}

function allowed(user, capability) {
  const permissions = {
    owner: ["*"],
    administrator: ["catalog.manage", "media.request", "media.confirm"],
    editor: ["catalog.manage", "media.request"],
    moderator: [],
    viewer: []
  };
  const permissionsForRole = permissions[user?.role] || [];
  return permissionsForRole.includes("*") || permissionsForRole.includes(capability);
}

async function bodyJson(request) {
  if (!(request.headers.get("content-type") || "").toLowerCase().includes("application/json")) {
    throw new Error("CONTENT_TYPE");
  }
  const declaredLength = Number(request.headers.get("content-length") || 0);
  if (declaredLength > 16 * 1024) throw new Error("BODY_TOO_LARGE");
  const raw = await request.text();
  if (new TextEncoder().encode(raw).length > 16 * 1024) throw new Error("BODY_TOO_LARGE");
  return JSON.parse(raw);
}

function validText(value, max, min = 1) {
  return typeof value === "string" && value.trim().length >= min && value.trim().length <= max;
}

function cursorEncode(timestamp, id) {
  return btoa(timestamp + "~" + id)
    .replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function cursorDecode(value) {
  try {
    const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
    const decoded = atob(normalized + "=".repeat((4 - normalized.length % 4) % 4));
    const splitAt = decoded.indexOf("~");
    if (splitAt <= 0) return null;
    const timestamp = decoded.slice(0, splitAt);
    const id = decoded.slice(splitAt + 1);
    if (!Number.isFinite(Date.parse(timestamp)) || !id || id.length > 128 ||
        /[\u0000-\u001f\u007f]/.test(id)) return null;
    return { timestamp, id };
  } catch {
    return null;
  }
}

function episodeCursorEncode(entryNumber, id) {
  return btoa(String(entryNumber) + "~" + id)
    .replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function episodeCursorDecode(value) {
  try {
    const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
    const decoded = atob(normalized + "=".repeat((4 - normalized.length % 4) % 4));
    const splitAt = decoded.indexOf("~");
    if (splitAt <= 0) return null;
    const entryNumber = Number(decoded.slice(0, splitAt));
    const id = decoded.slice(splitAt + 1);
    if (!Number.isInteger(entryNumber) || entryNumber < 0 || !id || id.length > 128 ||
        /[\u0000-\u001f\u007f]/.test(id)) return null;
    return { entryNumber, id };
  } catch {
    return null;
  }
}

async function audit(env, actorId, action, entityType, entityId, metadata = {}) {
  await env.DB.prepare(
    "INSERT INTO audit_events (id, actor_staff_id, action, entity_type, entity_id, metadata_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)"
  ).bind(
    crypto.randomUUID(),
    actorId || null,
    action,
    entityType,
    entityId,
    JSON.stringify(metadata),
    new Date().toISOString()
  ).run();
}

async function publicApprovedEpisodes(request, env, url) {
  const requestedPageSize = Number(url.searchParams.get("limit") || PAGE_SIZE);
  const pageSize = Number.isInteger(requestedPageSize) && requestedPageSize > 0
    ? Math.min(requestedPageSize, 100)
    : PAGE_SIZE;
  const cursorValue = url.searchParams.get("cursor");
  const cursor = cursorValue ? episodeCursorDecode(cursorValue) : null;
  if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);
  const entries = await env.DB.prepare(
    "SELECT e.id, e.catalog_item_id, e.entry_number, e.season_number, e.title, e.synopsis, e.created_at, " +
    "CASE WHEN e.entry_number <= COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) THEN 'legacy_bot' ELSE 'in_app' END AS playback_route, " +
    "CASE WHEN e.entry_number <= COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) THEN e.legacy_bot_link ELSE NULL END AS legacy_bot_link, " +
    "CASE WHEN e.entry_number > COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) THEN e.external_playback_url ELSE NULL END AS external_playback_url, " +
    "i.slug AS parent_slug, i.title AS parent_title " +
    "FROM catalog_entries e JOIN catalog_items i ON i.id = e.catalog_item_id " +
    "WHERE i.slug = 'detective-conan' AND i.status = 'published' AND i.content_type = 'series' AND e.status = 'published' " +
    "AND e.entry_type = 'episode' " +
    "AND (EXISTS (SELECT 1 FROM media_assets m WHERE m.catalog_entry_id = e.id " +
    "AND m.status IN ('pending', 'ready') AND ((m.status = 'ready' AND m.ingestion_status = 'imported') OR EXISTS (" +
    "SELECT 1 FROM upload_requests ur JOIN telegram_upload_approvals ua ON ua.upload_request_id = ur.id " +
    "WHERE ur.id = m.upload_request_id))) OR e.entry_number <= COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) " +
    "OR (e.entry_number > COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) AND e.external_playback_url IS NOT NULL)) " +
    "AND (? IS NULL OR e.entry_number > ? OR (e.entry_number = ? AND e.id > ?)) " +
    "ORDER BY e.entry_number ASC, e.id ASC LIMIT ?"
  ).bind(
    cursor?.entryNumber ?? null, cursor?.entryNumber ?? null, cursor?.entryNumber ?? null,
    cursor?.id || null, pageSize + 1
  ).all();
  const rows = entries.results || [];
  const hasMore = rows.length > pageSize;
  if (hasMore) rows.pop();
  const ids = rows.map(row => row.id);
  let mediaByEntry = new Map();
  if (ids.length) {
    const placeholders = ids.map(() => "?").join(", ");
    const media = await env.DB.prepare(
      "SELECT id, catalog_entry_id, quality_label, container, mime_type, duration_ms, " +
      "COALESCE(ingested_file_size_bytes, file_size_bytes) AS file_size_bytes, " +
      "telegram_chat_id, telegram_message_id, status " +
      "FROM media_assets WHERE catalog_entry_id IN (" + placeholders + ") " +
      "AND status IN ('pending', 'ready') AND ((status = 'ready' AND ingestion_status = 'imported') OR EXISTS (" +
      "SELECT 1 FROM upload_requests ur JOIN telegram_upload_approvals ua ON ua.upload_request_id = ur.id " +
      "WHERE ur.id = media_assets.upload_request_id)) ORDER BY quality_label"
    ).bind(...ids).all();
    mediaByEntry = new Map();
    for (const asset of media.results || []) {
      const list = mediaByEntry.get(asset.catalog_entry_id) || [];
      list.push({ ...asset, playback_url: null });
      mediaByEntry.set(asset.catalog_entry_id, list);
    }
  }
  const items = rows.map(entry => ({
    ...entry,
    media: mediaByEntry.get(entry.id) || []
  }));
  const last = rows[rows.length - 1];
  return reply(request, env, {
    items,
    next_cursor: hasMore && last ? episodeCursorEncode(last.entry_number, last.id) : null,
    page_size: pageSize
  });
}

async function publicCatalog(request, env, path, url) {
  if (path === "/v1/catalog/episodes") {
    return publicApprovedEpisodes(request, env, url);
  }
  if (path === "/v1/catalog") {
    const type = url.searchParams.get("type");
    const query = url.searchParams.get("q")?.trim() || null;
    if (type && !CONTENT_TYPES.has(type)) return reply(request, env, { error: "invalid_content_type" }, 400);
    if (query && query.length > 60) return reply(request, env, { error: "search_query_too_long" }, 400);
    const cursorValue = url.searchParams.get("cursor");
    const cursor = cursorValue ? cursorDecode(cursorValue) : null;
    if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);

    const rows = await env.DB.prepare(
      "SELECT id, content_type, slug, title, synopsis, poster_url, banner_url, release_year, published_at " +
      "FROM catalog_items WHERE status = 'published' " +
      "AND (? IS NULL OR content_type = ?) " +
      "AND (content_type <> 'news' OR EXISTS (SELECT 1 FROM telegram_news_submissions n WHERE n.catalog_item_id = catalog_items.id AND n.status = 'approved')) " +
      "AND (? IS NULL OR title LIKE ? COLLATE NOCASE) " +
      "AND (? IS NULL OR published_at < ? OR (published_at = ? AND id < ?)) " +
      "ORDER BY published_at DESC, id DESC LIMIT ?"
    ).bind(
      type || null, type || null,
      query, query ? query + "%" : null,
      cursor?.timestamp || null,
      cursor?.timestamp || null, cursor?.timestamp || null, cursor?.id || null,
      PAGE_SIZE + 1
    ).all();

    const items = rows.results || [];
    const hasMore = items.length > PAGE_SIZE;
    if (hasMore) items.pop();
    const last = items[items.length - 1];
    return reply(request, env, {
      items,
      next_cursor: hasMore && last ? cursorEncode(last.published_at, last.id) : null,
      page_size: PAGE_SIZE
    });
  }

  let slug;
  try { slug = decodeURIComponent(path.slice("/v1/catalog/".length)); } catch {
    return reply(request, env, { error: "invalid_slug" }, 400);
  }
  if (!validText(slug, 100)) return reply(request, env, { error: "invalid_slug" }, 400);
  const item = await env.DB.prepare(
    "SELECT id, content_type, slug, title, synopsis, poster_url, banner_url, release_year, published_at " +
    "FROM catalog_items WHERE slug = ? AND status = 'published' " +
    "AND (content_type <> 'news' OR EXISTS (SELECT 1 FROM telegram_news_submissions n WHERE n.catalog_item_id = catalog_items.id AND n.status = 'approved')) LIMIT 1"
  ).bind(slug).first();
  if (!item) return reply(request, env, { error: "catalog_item_not_found" }, 404);

  // A viewer requesting one episode must not be limited to the first 500 entries.
  const requestedNumber = new URL(request.url).searchParams.get("entry_number");
  if (requestedNumber !== null && (!/^[1-9][0-9]{0,8}$/.test(requestedNumber))) {
    return reply(request, env, { error: "invalid_entry_number" }, 400);
  }
  const entryNumber = requestedNumber === null ? null : Number(requestedNumber);
  const [entriesResult, mediaResult] = await Promise.all([
    env.DB.prepare(
      "SELECT id, entry_type, season_number, entry_number, title, synopsis, sort_order, published_at, " +
      "CASE WHEN entry_number <= COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) THEN 'legacy_bot' ELSE 'in_app' END AS playback_route, " +
      "CASE WHEN entry_number <= COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) THEN legacy_bot_link ELSE NULL END AS legacy_bot_link, " +
      "CASE WHEN entry_number > COALESCE((SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1), 1122) THEN external_playback_url ELSE NULL END AS external_playback_url " +
      "FROM catalog_entries WHERE catalog_item_id = ? AND status = 'published' " +
      (entryNumber === null ? "" : "AND entry_number = ? ") +
      "ORDER BY sort_order ASC, season_number ASC, entry_number ASC LIMIT 500"
    ).bind(...(entryNumber === null ? [item.id] : [item.id, entryNumber])).all(),
    env.DB.prepare(
      "SELECT id, catalog_entry_id, quality_label, container, source_kind, mime_type, duration_ms, " +
      "COALESCE(ingested_file_size_bytes, file_size_bytes) AS file_size_bytes, status, ingestion_status, " +
      "telegram_chat_id, telegram_message_id " +
      "FROM media_assets WHERE catalog_item_id = ? AND status IN ('pending', 'ready') AND (" +
      "(status = 'ready' AND ingestion_status = 'imported') OR EXISTS (" +
      "SELECT 1 FROM upload_requests ur JOIN telegram_upload_approvals ua ON ua.upload_request_id = ur.id " +
      "WHERE ur.id = media_assets.upload_request_id)) " +
      (entryNumber === null ? "" : "AND catalog_entry_id IN (SELECT id FROM catalog_entries WHERE catalog_item_id = ? AND entry_number = ? AND status = 'published') ") +
      "ORDER BY catalog_entry_id, quality_label"
    ).bind(...(entryNumber === null ? [item.id] : [item.id, item.id, entryNumber])).all()
  ]);

  // Telegram message coordinates are public catalog metadata, not credentials.
  // Each viewer resolves the message with their own TDLib session; no owner relay or
  // Cloudflare media proxy participates in playback.
  const publicMedia = (mediaResult.results || []).map(asset => ({
    ...asset,
    playback_url: null
  }));
  return reply(request, env, {
    item,
    entries: entriesResult.results || [],
    media: publicMedia
  });
}

async function adminCatalogList(request, env, user, url) {
  if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
  const type = url.searchParams.get("type");
  const status = url.searchParams.get("status");
  if (type && !CONTENT_TYPES.has(type)) return reply(request, env, { error: "invalid_content_type" }, 400);
  if (status && !["draft", "published", "archived"].includes(status)) return reply(request, env, { error: "invalid_status" }, 400);
  const cursorValue = url.searchParams.get("cursor");
  const cursor = cursorValue ? cursorDecode(cursorValue) : null;
  if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);
  const result = await env.DB.prepare(
    "SELECT id, content_type, slug, title, poster_url, status, published_at, created_at, updated_at " +
    "FROM catalog_items WHERE (? IS NULL OR content_type = ?) AND (? IS NULL OR status = ?) " +
    "AND (? IS NULL OR created_at < ? OR (created_at = ? AND id < ?)) " +
    "ORDER BY created_at DESC, id DESC LIMIT ?"
  ).bind(
    type || null, type || null, status || null, status || null,
    cursor?.timestamp || null, cursor?.timestamp || null, cursor?.timestamp || null, cursor?.id || null,
    PAGE_SIZE + 1
  ).all();
  const items = result.results || [];
  const hasMore = items.length > PAGE_SIZE;
  if (hasMore) items.pop();
  const last = items[items.length - 1];
  return reply(request, env, {
    items,
    next_cursor: hasMore && last ? cursorEncode(last.created_at, last.id) : null,
    page_size: PAGE_SIZE
  });
}

function validHttpsUrl(value) {
  if (value == null || value === "") return true;
  if (typeof value !== "string" || value.length > 2048) return false;
  try {
    const parsed = new URL(value);
    return parsed.protocol === "https:";
  } catch {
    return false;
  }
}

function validLegacyBotLink(value) {
  if (value == null || value === "") return true;
  if (typeof value !== "string" || value.length > 2048) return false;
  try {
    const parsed = new URL(value);
    const host = parsed.hostname.toLowerCase();
    const botName = parsed.pathname.split("/").filter(Boolean)[0] || "";
    return parsed.protocol === "https:" &&
      (host === "t.me" || host === "telegram.me") &&
      /^[a-zA-Z][a-zA-Z0-9_]{3,31}$/.test(botName) &&
      (parsed.searchParams.has("start") || parsed.searchParams.has("startapp"));
  } catch {
    return false;
  }
}

async function adminCatalog(request, env, user, path, method) {
  // Seed editable placeholders without changing playback routing or existing content.
  const seedMatch = path.match(/^\/v1\/admin\/catalog\/items\/([a-f0-9-]{36})\/seed-slots$/i);
  if (method === "POST" && seedMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const parent = await env.DB.prepare(
      "SELECT id, content_type, slug FROM catalog_items WHERE id = ? LIMIT 1"
    ).bind(seedMatch[1]).first();
    if (!parent) return reply(request, env, { error: "catalog_item_not_found" }, 404);
    const isEpisode = parent.content_type === "series" && parent.slug === "detective-conan";
    if (!isEpisode && parent.content_type !== "manga") return reply(request, env, { error: "invalid_seed_parent" }, 400);
    const count = isEpisode ? 1225 : 1000;
    const kind = isEpisode ? "episode" : "chapter";
    const label = isEpisode ? "الحلقة " : "الفصل ";
    const now = new Date().toISOString();
    const result = await env.DB.prepare(
      "WITH RECURSIVE seq(n) AS (VALUES(1) UNION ALL SELECT n + 1 FROM seq WHERE n < ?) " +
      "INSERT OR IGNORE INTO catalog_entries " +
      "(id, catalog_item_id, entry_type, season_number, entry_number, title, sort_order, status, created_at, updated_at) " +
      "SELECT lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-' || lower(hex(randomblob(2))) || '-' || lower(hex(randomblob(2))) || '-' || lower(hex(randomblob(6))), ?, ?, ?, n, ? || n, n, 'draft', ?, ? FROM seq " +
      "WHERE NOT EXISTS (SELECT 1 FROM catalog_entries e WHERE e.catalog_item_id = ? AND e.entry_type = ? AND e.entry_number = n)"
    ).bind(count, parent.id, kind, isEpisode ? 1 : null, label, now, now, parent.id, kind).run();
    return reply(request, env, { created_entries: result.meta?.changes ?? 0, through: count, entry_type: kind, idempotent: true });
  }
  if (method === "POST" && path === "/v1/admin/catalog/conan/legacy-episodes/bootstrap") {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const settings = await env.DB.prepare(
      "SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1 LIMIT 1"
    ).first();
    const cutoff = settings?.legacy_cutoff ?? 1122;
    const series = await env.DB.prepare(
      "SELECT id, status FROM catalog_items WHERE slug = 'detective-conan' AND content_type = 'series' LIMIT 1"
    ).first();
    if (!series) return reply(request, env, { error: "conan_series_missing" }, 404);
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE catalog_items SET status = 'published', published_at = COALESCE(published_at, ?), updated_at = ? WHERE id = ?"
    ).bind(now, now, series.id).run();
    const seeded = await env.DB.prepare(
      "WITH RECURSIVE seq(n) AS (VALUES(1) UNION ALL SELECT n + 1 FROM seq WHERE n < ?) " +
      "INSERT OR IGNORE INTO catalog_entries " +
      "(id, catalog_item_id, entry_type, season_number, entry_number, title, synopsis, sort_order, status, published_at, created_at, updated_at) " +
      "SELECT lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-' || lower(hex(randomblob(2))) || '-' || lower(hex(randomblob(2))) || '-' || lower(hex(randomblob(6))), " +
      "?, 'episode', 1, n, 'الحلقة ' || n, 'مدخل ترقيم لإدارة رابط المشاهدة', n, 'published', ?, ?, ? FROM seq"
    ).bind(cutoff, series.id, now, now, now).run();
    const created = seeded.meta?.changes ?? 0;
    await audit(env, user.id, "catalog.legacy_episodes.bootstrapped", "catalog_item", series.id, {
      legacy_cutoff: cutoff,
      created_entries: created
    });
    return reply(request, env, {
      series_id: series.id,
      legacy_cutoff: cutoff,
      created_entries: created,
      idempotent: true
    });
  }

  if (method === "GET" && path === "/v1/admin/catalog/routing") {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const settings = await env.DB.prepare(
      "SELECT legacy_cutoff, updated_at FROM catalog_routing_settings WHERE singleton = 1 LIMIT 1"
    ).first();
    return reply(request, env, { legacy_cutoff: settings?.legacy_cutoff ?? 1122, updated_at: settings?.updated_at || null });
  }

  if (method === "PATCH" && path === "/v1/admin/catalog/routing") {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    if (!Number.isInteger(body.legacy_cutoff) || body.legacy_cutoff < 0 || body.legacy_cutoff > 20000) {
      return reply(request, env, { error: "invalid_legacy_cutoff" }, 400);
    }
    const now = new Date().toISOString();
    await env.DB.prepare(
      "INSERT INTO catalog_routing_settings (singleton, legacy_cutoff, updated_by, updated_at) VALUES (1, ?, ?, ?) " +
      "ON CONFLICT(singleton) DO UPDATE SET legacy_cutoff = excluded.legacy_cutoff, updated_by = excluded.updated_by, updated_at = excluded.updated_at"
    ).bind(body.legacy_cutoff, user.id, now).run();
    await audit(env, user.id, "catalog.routing.updated", "catalog_routing_settings", "1", { legacy_cutoff: body.legacy_cutoff });
    return reply(request, env, { legacy_cutoff: body.legacy_cutoff, updated: true });
  }

  if (method === "GET" && path === "/v1/admin/catalog/items") {
    return adminCatalogList(request, env, user, new URL(request.url));
  }

  const itemPatchMatch = path.match(/^\/v1\/admin\/catalog\/items\/([a-f0-9-]{36})$/i);
  if (method === "PATCH" && itemPatchMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    const id = itemPatchMatch[1];
    const existing = await env.DB.prepare(
      "SELECT title, synopsis, poster_url, banner_url, release_year FROM catalog_items WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!existing) return reply(request, env, { error: "catalog_item_not_found" }, 404);
    const title = body.title === undefined ? existing.title : (typeof body.title === "string" ? body.title.trim() : "");
    const synopsis = body.synopsis === undefined ? existing.synopsis : body.synopsis;
    const poster = body.poster_url === undefined ? existing.poster_url : body.poster_url;
    const banner = body.banner_url === undefined ? existing.banner_url : body.banner_url;
    const year = body.release_year === undefined ? existing.release_year : body.release_year;
    if (!validText(title, 160) ||
        (synopsis != null && !validText(synopsis, 3000, 0)) ||
        !validHttpsUrl(poster) || !validHttpsUrl(banner) ||
        (year != null && (!Number.isInteger(year) || year < 1900 || year > 2200))) {
      return reply(request, env, { error: "invalid_catalog_item_update" }, 400);
    }
    await env.DB.prepare(
      "UPDATE catalog_items SET title = ?, synopsis = ?, poster_url = ?, banner_url = ?, release_year = ?, updated_at = ? WHERE id = ?"
    ).bind(title, synopsis?.trim() || null, poster || null, banner || null, year, new Date().toISOString(), id).run();
    await audit(env, user.id, "catalog.item.updated", "catalog_item", id);
    return reply(request, env, { id, updated: true });
  }

  const itemActionMatch = path.match(/^\/v1\/admin\/catalog\/items\/([a-f0-9-]{36})\/(publish|archive)$/i);
  if (method === "POST" && itemActionMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const [, id, action] = itemActionMatch;
    const item = await env.DB.prepare("SELECT id, content_type, status FROM catalog_items WHERE id = ? LIMIT 1").bind(id).first();
    if (!item) return reply(request, env, { error: "catalog_item_not_found" }, 404);
    if (action === "publish") {
      if (["series", "manga"].includes(item.content_type)) {
        const entry = await env.DB.prepare(
          "SELECT id FROM catalog_entries WHERE catalog_item_id = ? AND status = 'published' LIMIT 1"
        ).bind(id).first();
        if (!entry) return reply(request, env, { error: "published_entry_required" }, 409);
      } else if (!["news", "post"].includes(item.content_type)) {
        const media = await env.DB.prepare(
          "SELECT id FROM media_assets m WHERE m.catalog_item_id = ? AND m.status = 'ready' AND m.ingestion_status = 'imported' " +
          "AND EXISTS (SELECT 1 FROM upload_requests ur JOIN telegram_upload_approvals ua ON ua.upload_request_id = ur.id WHERE ur.id = m.upload_request_id) LIMIT 1"
        ).bind(id).first();
        if (!media) return reply(request, env, { error: "ingested_media_required" }, 409);
      }
    }
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE catalog_items SET status = ?, published_at = CASE WHEN ? = 'published' THEN COALESCE(published_at, ?) ELSE published_at END, updated_at = ? WHERE id = ?"
    ).bind(action === "publish" ? "published" : "archived", action === "publish" ? "published" : "archived", now, now, id).run();
    await audit(env, user.id, action === "publish" ? "catalog.item.published" : "catalog.item.archived", "catalog_item", id);
    return reply(request, env, { id, status: action === "publish" ? "published" : "archived" });
  }

  if (method === "POST" && path === "/v1/admin/catalog/items") {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch (error) {
      return reply(request, env, { error: error.message === "BODY_TOO_LARGE" ? "payload_too_large" : "invalid_request_body" }, error.message === "BODY_TOO_LARGE" ? 413 : 400);
    }
    const type = body.content_type;
    if (type === "news") return reply(request, env, { error: "news_must_come_from_telegram_channel" }, 403);
    const slug = typeof body.slug === "string" ? body.slug.trim().toLowerCase() : "";
    const title = typeof body.title === "string" ? body.title.trim() : "";
    if (!CONTENT_TYPES.has(type) || !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(slug) || slug.length > 100 ||
        !validText(title, 160) || (body.synopsis != null && !validText(body.synopsis, 3000, 0))) {
      return reply(request, env, { error: "invalid_catalog_item" }, 400);
    }
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    try {
      await env.DB.prepare(
        "INSERT INTO catalog_items (id, content_type, slug, title, synopsis, poster_url, banner_url, release_year, status, created_by, created_at, updated_at) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'draft', ?, ?, ?)"
      ).bind(
        id, type, slug, title, body.synopsis?.trim() || null,
        body.poster_url || null, body.banner_url || null,
        Number.isInteger(body.release_year) && body.release_year >= 1900 && body.release_year <= 2200 ? body.release_year : null,
        user.id, now, now
      ).run();
    } catch {
      return reply(request, env, { error: "slug_unavailable" }, 409);
    }
    await audit(env, user.id, "catalog.item.created", "catalog_item", id, { content_type: type, slug });
    return reply(request, env, { id, status: "draft" }, 201);
  }

  const publishEntryMatch = path.match(/^\/v1\/admin\/catalog\/entries\/([a-f0-9-]{36})\/publish$/i);
  if (method === "POST" && publishEntryMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const id = publishEntryMatch[1];
    const entry = await env.DB.prepare(
      "SELECT id, catalog_item_id, entry_type, status FROM catalog_entries WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!entry) return reply(request, env, { error: "catalog_entry_not_found" }, 404);
    const media = await env.DB.prepare(
      "SELECT ur.id FROM upload_requests ur " +
      "JOIN telegram_upload_approvals ua ON ua.upload_request_id = ur.id " +
      "WHERE ur.catalog_entry_id = ? " +
      "AND EXISTS (SELECT 1 FROM media_assets m WHERE m.upload_request_id = ur.id " +
      "AND m.status = 'ready' AND m.ingestion_status = 'imported' " +
      "AND m.telegram_chat_id IS NOT NULL AND m.telegram_message_id IS NOT NULL) " +
      "AND NOT EXISTS (SELECT 1 FROM json_each(COALESCE(ur.expected_qualities_json, '[]')) expected " +
      "WHERE NOT EXISTS (SELECT 1 FROM media_assets m WHERE m.upload_request_id = ur.id " +
      "AND m.quality_label = expected.value AND m.status = 'ready' AND m.ingestion_status = 'imported' " +
      "AND m.telegram_chat_id IS NOT NULL AND m.telegram_message_id IS NOT NULL)) " +
      "LIMIT 1"
    ).bind(id).first();
    if (!media) return reply(request, env, { error: "ingested_media_required" }, 409);
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE catalog_entries SET status = 'published', published_at = COALESCE(published_at, ?), updated_at = ? WHERE id = ?"
    ).bind(now, now, id).run();
    // A published entry must belong to a publicly visible catalog item.
    // Promote the parent so the viewer catalog can discover it.
    await env.DB.prepare(
      "UPDATE catalog_items SET status = 'published', published_at = COALESCE(published_at, ?), updated_at = ? " +
      "WHERE id = ? AND status <> 'published'"
    ).bind(now, now, entry.catalog_item_id).run();
    await env.DB.prepare(
      "UPDATE upload_requests SET status = 'confirmed', confirmed_by = ?, confirmed_at = ?, updated_at = ? " +
      "WHERE id = ? AND status IN ('pending', 'collecting')"
    ).bind(user.id, now, now, media.id).run();
    await audit(env, user.id, "catalog.entry.published", "catalog_entry", id);
    return reply(request, env, { id, status: "published" });
  }

  const entryPatchMatch = path.match(/^\/v1\/admin\/catalog\/entries\/([a-f0-9-]{36})$/i);
  if (method === "PATCH" && entryPatchMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    const id = entryPatchMatch[1];
    const existing = await env.DB.prepare(
      "SELECT entry_type, season_number, entry_number, title, synopsis, sort_order FROM catalog_entries WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!existing) return reply(request, env, { error: "catalog_entry_not_found" }, 404);
    const title = body.title === undefined ? existing.title : (typeof body.title === "string" ? body.title.trim() : "");
    const synopsis = body.synopsis === undefined ? existing.synopsis : body.synopsis;
    const season = body.season_number === undefined ? existing.season_number : body.season_number;
    const number = body.entry_number === undefined ? existing.entry_number : body.entry_number;
    const sortOrder = body.sort_order === undefined ? existing.sort_order : body.sort_order;
    if (!validText(title, 160) ||
        (synopsis != null && !validText(synopsis, 3000, 0)) ||
        (season != null && (!Number.isInteger(season) || season < 0)) ||
        (number != null && (!Number.isInteger(number) || number < 0)) ||
        !Number.isInteger(sortOrder)) {
      return reply(request, env, { error: "invalid_catalog_entry_update" }, 400);
    }
    if ((existing.entry_type === "episode" && (season === null || number === null)) ||
        (existing.entry_type === "chapter" && number === null)) {
      return reply(request, env, { error: "entry_number_required" }, 400);
    }
    try {
      await env.DB.prepare(
        "UPDATE catalog_entries SET title = ?, synopsis = ?, season_number = ?, entry_number = ?, sort_order = ?, updated_at = ? WHERE id = ?"
      ).bind(title, synopsis?.trim() || null, season, number, sortOrder, new Date().toISOString(), id).run();
    } catch {
      return reply(request, env, { error: "entry_number_conflict" }, 409);
    }
    await audit(env, user.id, "catalog.entry.updated", "catalog_entry", id);
    return reply(request, env, { id, updated: true });
  }

  const externalSourceMatch = new RegExp("^/v1/admin/catalog/entries/([a-f0-9-]{36})/video-source$", "i").exec(path);
  if (method === "PATCH" && externalSourceMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    const raw = body.external_playback_url;
    const source = typeof raw === "string" ? raw.trim() : raw == null ? null : false;
    if (source === false || !validHttpsUrl(source)) {
      return reply(request, env, { error: "invalid_external_playback_url" }, 400);
    }
    if (source) {
      try {
        const parsed = new URL(source);
        if (parsed.username || parsed.password || ["localhost", "127.0.0.1", "::1"].includes(parsed.hostname.toLowerCase())) {
          return reply(request, env, { error: "invalid_external_playback_url" }, 400);
        }
      } catch {
        return reply(request, env, { error: "invalid_external_playback_url" }, 400);
      }
    }
    const id = externalSourceMatch[1];
    const entry = await env.DB.prepare(
      "SELECT e.id, e.entry_type, e.entry_number, i.slug AS parent_slug FROM catalog_entries e " +
      "JOIN catalog_items i ON i.id = e.catalog_item_id WHERE e.id = ? LIMIT 1"
    ).bind(id).first();
    if (!entry) return reply(request, env, { error: "catalog_entry_not_found" }, 404);
    if (entry.entry_type !== "episode" || entry.parent_slug !== "detective-conan") {
      return reply(request, env, { error: "video_source_requires_conan_episode" }, 400);
    }
    const settings = await env.DB.prepare(
      "SELECT legacy_cutoff FROM catalog_routing_settings WHERE singleton = 1 LIMIT 1"
    ).first();
    if (entry.entry_number <= (settings?.legacy_cutoff ?? 1122)) {
      return reply(request, env, { error: "legacy_route_active" }, 409);
    }
    await env.DB.prepare(
      "UPDATE catalog_entries SET external_playback_url = ?, updated_at = ? WHERE id = ?"
    ).bind(source || null, new Date().toISOString(), id).run();
    await audit(env, user.id, "catalog.external_source.updated", "catalog_entry", id, { has_source: Boolean(source) });
    return reply(request, env, { id, external_playback_url: source || null, updated: true });
  }

  const legacyLinkMatch = new RegExp("^/v1/admin/catalog/entries/([a-f0-9-]{36})/legacy-link$", "i").exec(path);
  if (method === "PATCH" && legacyLinkMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    const raw = body.legacy_bot_link;
    const link = typeof raw === "string" ? raw.trim() : raw == null ? null : false;
    if (link === false || !validLegacyBotLink(link)) {
      return reply(request, env, { error: "invalid_legacy_bot_link" }, 400);
    }
    const id = legacyLinkMatch[1];
    const entry = await env.DB.prepare(
      "SELECT e.id, e.entry_type, i.slug AS parent_slug FROM catalog_entries e " +
      "JOIN catalog_items i ON i.id = e.catalog_item_id WHERE e.id = ? LIMIT 1"
    ).bind(id).first();
    if (!entry) return reply(request, env, { error: "catalog_entry_not_found" }, 404);
    if (entry.entry_type !== "episode" || entry.parent_slug !== "detective-conan") {
      return reply(request, env, { error: "legacy_link_requires_conan_episode" }, 400);
    }
    await env.DB.prepare(
      "UPDATE catalog_entries SET legacy_bot_link = ?, updated_at = ? WHERE id = ?"
    ).bind(link || null, new Date().toISOString(), id).run();
    await audit(env, user.id, "catalog.legacy_link.updated", "catalog_entry", id, { has_link: Boolean(link) });
    return reply(request, env, { id, legacy_bot_link: link || null, updated: true });
  }

  const entryMatch = path.match(/^\/v1\/admin\/catalog\/items\/([a-f0-9-]{36})\/entries$/i);
  if (method === "GET" && entryMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const parentId = entryMatch[1];
    const parent = await env.DB.prepare(
      "SELECT id FROM catalog_items WHERE id = ? LIMIT 1"
    ).bind(parentId).first();
    if (!parent) return reply(request, env, { error: "catalog_item_not_found" }, 404);
    const params = new URL(request.url).searchParams;
    if (params.get("next_number") === "1") {
      const next = await env.DB.prepare(
        "SELECT COALESCE(MAX(entry_number), 0) + 1 AS next_number FROM catalog_entries WHERE catalog_item_id = ? AND entry_type IN ('episode', 'chapter')"
      ).bind(parentId).first();
      return reply(request, env, { next_number: next?.next_number ?? 1 });
    }
    const offset = Number(params.get("offset") || 0);
    if (!Number.isSafeInteger(offset) || offset < 0 || offset > 1000000) return reply(request, env, { error: "invalid_offset" }, 400);
    const episodeNumberRaw = new URL(request.url).searchParams.get("episode_number");
    const episodeNumber = episodeNumberRaw == null ? null : Number(episodeNumberRaw);
    if (episodeNumberRaw != null && (!Number.isInteger(episodeNumber) || episodeNumber < 1 || episodeNumber > 20000)) {
      return reply(request, env, { error: "invalid_episode_number" }, 400);
    }
    const result = await env.DB.prepare(
      "SELECT id, entry_type, season_number, entry_number, title, synopsis, status, sort_order, created_at, legacy_bot_link, external_playback_url " +
      "FROM catalog_entries WHERE catalog_item_id = ? AND (? IS NULL OR (entry_type = 'episode' AND entry_number = ?)) " +
      "ORDER BY COALESCE(season_number, 0) ASC, COALESCE(entry_number, 0) ASC, sort_order ASC, id ASC LIMIT 100 OFFSET ?"
    ).bind(parentId, episodeNumber, episodeNumber, offset).all();
    return reply(request, env, { items: result.results || [], page_size: 100, next_offset: (result.results || []).length === 100 ? offset + 100 : null });
  }
  if (method === "POST" && entryMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch (error) {
      return reply(request, env, { error: error.message === "BODY_TOO_LARGE" ? "payload_too_large" : "invalid_request_body" }, error.message === "BODY_TOO_LARGE" ? 413 : 400);
    }
    const parentId = entryMatch[1];
    const parent = await env.DB.prepare("SELECT id, content_type FROM catalog_items WHERE id = ? LIMIT 1").bind(parentId).first();
    if (!parent) return reply(request, env, { error: "catalog_item_not_found" }, 404);
    const entryType = body.entry_type;
    const title = typeof body.title === "string" ? body.title.trim() : "";
    const validParent =
      (parent.content_type === "series" && ["season", "episode", "part"].includes(entryType)) ||
      (parent.content_type === "manga" && entryType === "chapter") ||
      (["movie", "special", "ova", "ona"].includes(parent.content_type) && entryType === "part");
    if (!ENTRY_TYPES.has(entryType) || !validParent || !validText(title, 160)) {
      return reply(request, env, { error: "invalid_catalog_entry" }, 400);
    }
    const season = Number.isInteger(body.season_number) && body.season_number >= 0 ? body.season_number : null;
    const number = Number.isInteger(body.entry_number) && body.entry_number >= 0 ? body.entry_number : null;
    if ((entryType === "episode" && (season === null || number === null)) ||
        (entryType === "chapter" && number === null)) {
      return reply(request, env, { error: "entry_number_required" }, 400);
    }
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    try {
      await env.DB.prepare(
        "INSERT INTO catalog_entries (id, catalog_item_id, entry_type, season_number, entry_number, title, synopsis, sort_order, status, created_at, updated_at) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'draft', ?, ?)"
      ).bind(
        id, parentId, entryType, season, number, title,
        body.synopsis || null,
        Number.isInteger(body.sort_order) ? body.sort_order : 0,
        now, now
      ).run();
    } catch {
      return reply(request, env, { error: "entry_number_conflict" }, 409);
    }
    await audit(env, user.id, "catalog.entry.created", "catalog_entry", id, { parent_id: parentId, entry_type: entryType });
    return reply(request, env, { id, status: "draft" }, 201);
  }

  return null;
}

async function adminUploads(request, env, user, path, method) {
  if (method === "POST" && path === "/v1/admin/upload-requests") {
    if (!allowed(user, "media.request")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch (error) {
      return reply(request, env, { error: error.message === "BODY_TOO_LARGE" ? "payload_too_large" : "invalid_request_body" }, error.message === "BODY_TOO_LARGE" ? 413 : 400);
    }
    if (typeof body.catalog_item_id !== "string") return reply(request, env, { error: "catalog_item_required" }, 400);
    const item = await env.DB.prepare("SELECT id FROM catalog_items WHERE id = ? LIMIT 1").bind(body.catalog_item_id).first();
    if (!item) return reply(request, env, { error: "catalog_item_not_found" }, 404);
    if (body.catalog_entry_id != null) {
      const entry = await env.DB.prepare(
        "SELECT id FROM catalog_entries WHERE id = ? AND catalog_item_id = ? LIMIT 1"
      ).bind(body.catalog_entry_id, body.catalog_item_id).first();
      if (!entry) return reply(request, env, { error: "catalog_entry_not_found" }, 404);
    }
    const qualities = body.expected_qualities ?? [];
    if (!Array.isArray(qualities) || qualities.length > 10 ||
        qualities.some(value => typeof value !== "string" || !QUALITY_PATTERN.test(value.trim()))) {
      return reply(request, env, { error: "invalid_quality_list" }, 400);
    }
    if (body.notes != null && !validText(body.notes, 500, 0)) {
      return reply(request, env, { error: "invalid_notes" }, 400);
    }
    const open = await env.DB.prepare(
      "SELECT id, telegram_request_message_id FROM upload_requests WHERE status IN ('pending','collecting') ORDER BY (telegram_request_message_id IS NOT NULL) DESC, created_at ASC LIMIT 1"
    ).first();
    if (open) {
      const notification = await sendUploadRequestToTelegram(env, open.id);
      return reply(request, env, {
        id: open.id, status: "existing_request",
        notification_status: notification.reason || "sent",
        error: "another_upload_request_active"
      }, 409);
    }
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    await env.DB.prepare(
      "INSERT INTO upload_requests (id, catalog_item_id, catalog_entry_id, requested_by, expected_qualities_json, status, notes, created_at, updated_at) " +
      "VALUES (?, ?, ?, ?, ?, 'pending', ?, ?, ?)"
    ).bind(
      id, body.catalog_item_id, body.catalog_entry_id || null,
      user.id, JSON.stringify([...new Set(qualities.map(value => value.trim()))]),
      body.notes?.trim() || null, now, now
    ).run();
    await audit(env, user.id, "media.upload_request.created", "upload_request", id, { catalog_item_id: body.catalog_item_id });
    const notification = await sendUploadRequestToTelegram(env, id);
    return reply(request, env, {
      id,
      status: notification.ok ? "collecting" : "pending",
      notification_status: notification.ok ? "sent" : notification.reason
    }, 201);
  }

  const replaceMatch = path.match(/^\/v1\/admin\/media\/([a-f0-9-]{36})\/replace$/i);
  if (method === "POST" && replaceMatch) {
    if (!allowed(user, "media.confirm")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    if (typeof body.replacement_media_asset_id !== "string") {
      return reply(request, env, { error: "replacement_media_asset_required" }, 400);
    }
    const current = await env.DB.prepare(
      "SELECT id, catalog_item_id, catalog_entry_id, quality_label, status FROM media_assets WHERE id = ? LIMIT 1"
    ).bind(replaceMatch[1]).first();
    const replacement = await env.DB.prepare(
      "SELECT id, catalog_item_id, catalog_entry_id, upload_request_id, quality_label, status, ingestion_status FROM media_assets WHERE id = ? LIMIT 1"
    ).bind(body.replacement_media_asset_id).first();
    if (!current || current.status !== "ready" || !replacement ||
        replacement.status !== "pending" || replacement.ingestion_status !== "queued" ||
        !replacement.upload_request_id) {
      return reply(request, env, { error: "replacement_media_not_found" }, 404);
    }
    if (current.catalog_item_id !== replacement.catalog_item_id ||
        current.catalog_entry_id !== replacement.catalog_entry_id ||
        current.quality_label !== replacement.quality_label) {
      return reply(request, env, { error: "replacement_media_mismatch" }, 409);
    }
    const approval = await env.DB.prepare(
      "SELECT upload_request_id FROM telegram_upload_approvals WHERE upload_request_id = ? LIMIT 1"
    ).bind(replacement.upload_request_id).first();
    if (!approval) return reply(request, env, { error: "telegram_approval_required" }, 403);
    const now = new Date().toISOString();
    try {
      await env.DB.batch([
        env.DB.prepare(
          "UPDATE media_assets SET replaces_media_asset_id = ?, updated_at = ? WHERE id = ? AND status = 'pending' AND ingestion_status = 'queued'"
        ).bind(current.id, now, replacement.id),
        env.DB.prepare(
          "UPDATE upload_requests SET status = 'confirmed', confirmed_by = ?, confirmed_at = ?, updated_at = ? WHERE id = ? AND status IN ('pending', 'collecting')"
        ).bind(user.id, now, now, replacement.upload_request_id)
      ]);
    } catch {
      return reply(request, env, { error: "media_replace_conflict" }, 409);
    }
    await audit(env, user.id, "media.asset.replacement_queued", "media_asset", current.id, {
      replacement_media_asset_id: replacement.id,
      quality_label: current.quality_label
    });
    return reply(request, env, {
      current_media_asset_id: current.id,
      replacement_media_asset_id: replacement.id,
      status: "queued_for_ingestion",
      current_variant_remains_active: true
    });
  }

  const mediaQualityMatch = path.match(/^\/v1\/admin\/media\/([a-f0-9-]{36})\/quality$/i);
  if (method === "POST" && mediaQualityMatch) {
    if (!allowed(user, "media.request")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    const quality = typeof body.quality_label === "string" ? body.quality_label.trim() : "";
    if (!QUALITY_PATTERN.test(quality)) return reply(request, env, { error: "invalid_quality_label" }, 400);
    const assetId = mediaQualityMatch[1];
    const asset = await env.DB.prepare(
      "SELECT id, upload_request_id, status FROM media_assets WHERE id = ? LIMIT 1"
    ).bind(assetId).first();
    if (!asset || asset.status !== "pending") return reply(request, env, { error: "pending_media_not_found" }, 404);
    const duplicate = await env.DB.prepare(
      "SELECT id FROM media_assets WHERE upload_request_id = ? AND quality_label = ? AND status = 'pending' AND id <> ? LIMIT 1"
    ).bind(asset.upload_request_id, quality, assetId).first();
    if (duplicate) return reply(request, env, { error: "duplicate_quality_in_request" }, 409);
    await env.DB.prepare(
      "UPDATE media_assets SET quality_label = ?, updated_at = ? WHERE id = ? AND status = 'pending'"
    ).bind(quality, new Date().toISOString(), assetId).run();
    await audit(env, user.id, "media.quality.updated", "media_asset", assetId, { quality_label: quality });
    return reply(request, env, { id: assetId, quality_label: quality });
  }

  const notifyMatch = path.match(/^\/v1\/admin\/upload-requests\/([a-f0-9-]{36})\/notify$/i);
  if (method === "POST" && notifyMatch) {
    if (!allowed(user, "media.request")) return reply(request, env, { error: "forbidden" }, 403);
    const id = notifyMatch[1];
    const row = await env.DB.prepare(
      "SELECT id, status FROM upload_requests WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!row || row.status !== "pending") return reply(request, env, { error: "pending_upload_request_not_found" }, 404);
    const notification = await sendUploadRequestToTelegram(env, id);
    if (!notification.ok) return reply(request, env, { error: notification.reason }, 502);
    await audit(env, user.id, "media.upload_request.notified", "upload_request", id);
    return reply(request, env, { id, status: "collecting", notification_status: "sent" });
  }

  const requestDetailMatch = path.match(/^\/v1\/admin\/upload-requests\/([a-f0-9-]{36})$/i);
  if (method === "GET" && requestDetailMatch) {
    if (!allowed(user, "media.request")) return reply(request, env, { error: "forbidden" }, 403);
    const id = requestDetailMatch[1];
    const row = await env.DB.prepare(
      "SELECT r.id, r.catalog_item_id, r.catalog_entry_id, r.expected_qualities_json, r.status, r.notes, r.created_at, " +
      "i.title AS item_title, i.content_type, e.title AS entry_title, " +
      "EXISTS (SELECT 1 FROM telegram_upload_approvals ua WHERE ua.upload_request_id = r.id) AS telegram_approved, " +
      "(SELECT COUNT(*) FROM media_assets m WHERE m.upload_request_id = r.id AND m.status = 'pending') AS received_media_count " +
      "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
      "LEFT JOIN catalog_entries e ON e.id = r.catalog_entry_id WHERE r.id = ? LIMIT 1"
    ).bind(id).first();
    if (!row) return reply(request, env, { error: "upload_request_not_found" }, 404);
    const assets = await env.DB.prepare(
      "SELECT id, quality_label, container, source_kind, mime_type, file_name, duration_ms, file_size_bytes, status, ingestion_status, telegram_message_id, created_at " +
      "FROM media_assets WHERE upload_request_id = ? ORDER BY created_at ASC LIMIT 30"
    ).bind(id).all();
    return reply(request, env, { request: row, media: assets.results || [] });
  }

  if (method === "GET" && path === "/v1/admin/upload-requests") {
    if (!allowed(user, "media.request")) return reply(request, env, { error: "forbidden" }, 403);
    const url = new URL(request.url);
    const cursorValue = url.searchParams.get("cursor");
    const cursor = cursorValue ? cursorDecode(cursorValue) : null;
    if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);
    const rows = await env.DB.prepare(
      "SELECT r.id, r.catalog_item_id, r.catalog_entry_id, r.expected_qualities_json, r.status, r.notes, r.created_at, " +
      "i.title AS item_title, i.content_type, e.title AS entry_title, " +
      "EXISTS (SELECT 1 FROM telegram_upload_approvals ua WHERE ua.upload_request_id = r.id) AS telegram_approved, " +
      "(SELECT COUNT(*) FROM media_assets m WHERE m.upload_request_id = r.id AND m.status = 'pending') AS received_media_count " +
      "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
      "LEFT JOIN catalog_entries e ON e.id = r.catalog_entry_id " +
      "WHERE r.status IN ('pending', 'collecting') " +
      "AND (? IS NULL OR r.created_at > ? OR (r.created_at = ? AND r.id > ?)) " +
      "ORDER BY r.created_at ASC, r.id ASC LIMIT ?"
    ).bind(
      cursor?.timestamp || null, cursor?.timestamp || null, cursor?.timestamp || null, cursor?.id || null,
      PAGE_SIZE + 1
    ).all();
    const items = rows.results || [];
    const hasMore = items.length > PAGE_SIZE;
    if (hasMore) items.pop();
    const last = items[items.length - 1];
    return reply(request, env, {
      items,
      next_cursor: hasMore && last ? cursorEncode(last.created_at, last.id) : null,
      page_size: PAGE_SIZE
    });
  }

  const retryMatch = path.match(/^\/v1\/admin\/upload-requests\/([a-f0-9-]{36})\/retry-notification$/i);
  if (method === "POST" && retryMatch) {
    if (!allowed(user, "media.request")) return reply(request, env, { error: "forbidden" }, 403);
    const id = retryMatch[1];
    const row = await env.DB.prepare(
      "SELECT id, status, telegram_request_message_id FROM upload_requests WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!row || !["pending", "collecting"].includes(row.status)) return reply(request, env, { error: "upload_request_not_open" }, 404);
    if (row.telegram_request_message_id) return reply(request, env, { id, notification_status: "already_sent" });
    const notification = await sendUploadRequestToTelegram(env, id);
    return reply(request, env, { id, notification_status: notification.ok ? "sent" : notification.reason }, notification.ok ? 200 : 409);
  }

  const match = path.match(/^\/v1\/admin\/upload-requests\/([a-f0-9-]{36})\/(confirm|cancel)$/i);
  if (method === "POST" && match) {
    const [, id, action] = match;
    const capability = action === "confirm" ? "media.confirm" : "media.request";
    if (!allowed(user, capability)) return reply(request, env, { error: "forbidden" }, 403);
    if (action === "confirm") {
      const approval = await env.DB.prepare(
        "SELECT upload_request_id FROM telegram_upload_approvals WHERE upload_request_id = ? LIMIT 1"
      ).bind(id).first();
      if (!approval) return reply(request, env, { error: "telegram_approval_required" }, 403);
    }
    const requestRow = await env.DB.prepare(
      "SELECT id, catalog_item_id, catalog_entry_id, status FROM upload_requests WHERE id = ? LIMIT 1"
    ).bind(id).first();
    if (!requestRow || !["pending", "collecting"].includes(requestRow.status)) {
      return reply(request, env, { error: "upload_request_not_open" }, 404);
    }

    const now = new Date().toISOString();
    if (action === "cancel") {
      await env.DB.prepare(
        "UPDATE upload_requests SET status = 'cancelled', updated_at = ? WHERE id = ? AND status IN ('pending', 'collecting')"
      ).bind(now, id).run();
      await audit(env, user.id, "media.upload_request.cancelled", "upload_request", id);
      return reply(request, env, { id, status: "cancelled" });
    }

    const assets = await env.DB.prepare(
      "SELECT id, quality_label FROM media_assets WHERE upload_request_id = ? AND status = 'pending' LIMIT 20"
    ).bind(id).all();
    if (!assets.results?.length) return reply(request, env, { error: "no_media_files_received" }, 409);

    try {
      const statements = [
        // Approval authorizes owner-side ingestion only. Public readiness is a
        // separate state and is never granted by a Telegram "Done" callback.
        env.DB.prepare(
          "UPDATE upload_requests SET status = 'confirmed', confirmed_by = ?, confirmed_at = ?, updated_at = ? WHERE id = ? AND status IN ('pending', 'collecting')"
        ).bind(user.id, now, now, id)
      ];
      await env.DB.batch(statements);
    } catch {
      return reply(request, env, { error: "media_publish_conflict" }, 409);
    }
    await audit(env, user.id, "media.upload_request.confirmed", "upload_request", id, {
      media_asset_ids: assets.results.map(asset => asset.id)
    });
    return reply(request, env, { id, status: "confirmed", queued_for_owner_ingestion: assets.results.length, published_variants: 0 });
  }

  return null;
}

async function publicNewsImage(request, env, slug) {
  if (!env.TELEGRAM_BOT_TOKEN) return reply(request, env, { error: "telegram_not_configured" }, 503);
  const row = await env.DB.prepare(
    "SELECT n.source_file_id, n.source_mime_type FROM telegram_news_submissions n " +
    "JOIN catalog_items i ON i.id = n.catalog_item_id " +
    "WHERE i.slug = ? AND i.content_type = 'news' AND i.status = 'published' " +
    "AND n.status = 'approved' AND n.source_file_id IS NOT NULL LIMIT 1"
  ).bind(slug).first();
  if (!row?.source_file_id) return reply(request, env, { error: "news_image_not_found" }, 404);

  const mime = String(row.source_mime_type || "").toLowerCase();
  if (!["image/jpeg", "image/png", "image/webp", "image/gif"].includes(mime)) {
    return reply(request, env, { error: "unsupported_news_image" }, 415);
  }

  let filePath;
  try {
    const telegramResponse = await fetch(
      "https://api.telegram.org/bot" + env.TELEGRAM_BOT_TOKEN + "/getFile",
      {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ file_id: row.source_file_id })
      }
    );
    const result = await telegramResponse.json();
    if (!telegramResponse.ok || result?.ok !== true || typeof result.result?.file_path !== "string") {
      return reply(request, env, { error: "telegram_file_unavailable" }, 502);
    }
    filePath = result.result.file_path;
  } catch {
    return reply(request, env, { error: "telegram_file_unavailable" }, 502);
  }

  const fileResponse = await fetch(
    "https://api.telegram.org/file/bot" + env.TELEGRAM_BOT_TOKEN + "/" + filePath
  );
  if (!fileResponse.ok || !fileResponse.body) {
    return reply(request, env, { error: "telegram_file_unavailable" }, 502);
  }
  return new Response(fileResponse.body, {
    status: 200,
    headers: {
      "content-type": mime,
      "cache-control": "public, max-age=3600",
      ...cors(request, env)
    }
  });
}

async function publicNews(request, env, url) {
  const cursorValue = url.searchParams.get("cursor");
  const cursor = cursorValue ? cursorDecode(cursorValue) : null;
  if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);
  const rows = await env.DB.prepare(
    "SELECT id, slug, title, synopsis, poster_url, published_at FROM catalog_items " +
    "WHERE status = 'published' AND content_type = 'news' " +
    "AND EXISTS (SELECT 1 FROM telegram_news_submissions n WHERE n.catalog_item_id = catalog_items.id AND n.status = 'approved') " +
    "AND (? IS NULL OR published_at < ? OR (published_at = ? AND id < ?)) " +
    "ORDER BY published_at DESC, id DESC LIMIT ?"
  ).bind(
    cursor?.timestamp || null, cursor?.timestamp || null, cursor?.timestamp || null, cursor?.id || null,
    PAGE_SIZE + 1
  ).all();
  const items = rows.results || [];
  const hasMore = items.length > PAGE_SIZE;
  if (hasMore) items.pop();
  const now = Date.now();
  const publicItems = items.map(item => {
    const publishedAt = Date.parse(item.published_at || "");
    return {
      ...item,
      is_new: Number.isFinite(publishedAt) && publishedAt <= now + 5 * 60_000 &&
        now - publishedAt <= 72 * 60 * 60_000
    };
  });
  const last = items[items.length - 1];
  return reply(request, env, {
    items: publicItems,
    next_cursor: hasMore && last ? cursorEncode(last.published_at, last.id) : null,
    page_size: PAGE_SIZE
  });
}

export async function handleCatalogRoute(request, env, user = null) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method.toUpperCase();

  const newsImageMatch = path.match(/^\/v1\/news\/([a-z0-9-]{1,100})\/image$/i);
  if (method === "GET" && newsImageMatch) {
    return publicNewsImage(request, env, newsImageMatch[1]);
  }
  if (method === "GET" && path === "/v1/news") {
    return publicNews(request, env, url);
  }
  if (method === "GET" && (path === "/v1/catalog" || path.startsWith("/v1/catalog/"))) {
    return publicCatalog(request, env, path, url);
  }

  if (!user) return reply(request, env, { error: "unauthorized" }, 401);
  const catalogResponse = await adminCatalog(request, env, user, path, method);
  if (catalogResponse) return catalogResponse;
  const uploadResponse = await adminUploads(request, env, user, path, method);
  if (uploadResponse) return uploadResponse;
  return reply(request, env, { error: "not_found" }, 404);
}
