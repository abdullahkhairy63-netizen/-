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
  const cursorValue = url.searchParams.get("cursor");
  const cursor = cursorValue ? cursorDecode(cursorValue) : null;
  if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);
  const entries = await env.DB.prepare(
    "SELECT e.id, e.catalog_item_id, e.entry_number, e.season_number, e.title, e.synopsis, e.created_at, " +
    "i.slug AS parent_slug, i.title AS parent_title " +
    "FROM catalog_entries e JOIN catalog_items i ON i.id = e.catalog_item_id " +
    "WHERE i.status = 'published' AND i.content_type = 'series' AND e.status = 'published' " +
    "AND e.entry_type = 'episode' " +
    "AND EXISTS (SELECT 1 FROM media_assets m WHERE m.catalog_entry_id = e.id " +
    "AND m.status = 'ready' AND m.ingestion_status = 'imported') " +
    "AND (? IS NULL OR e.created_at < ? OR (e.created_at = ? AND e.id < ?)) " +
    "ORDER BY e.created_at DESC, e.id DESC LIMIT ?"
  ).bind(
    cursor?.timestamp || null, cursor?.timestamp || null, cursor?.timestamp || null,
    cursor?.id || null, PAGE_SIZE + 1
  ).all();
  const rows = entries.results || [];
  const hasMore = rows.length > PAGE_SIZE;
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
      "AND status = 'ready' AND ingestion_status = 'imported' ORDER BY quality_label"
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
    next_cursor: hasMore && last ? cursorEncode(last.created_at, last.id) : null,
    page_size: PAGE_SIZE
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
    "FROM catalog_items WHERE slug = ? AND status = 'published' LIMIT 1"
  ).bind(slug).first();
  if (!item) return reply(request, env, { error: "catalog_item_not_found" }, 404);

  const [entriesResult, mediaResult] = await Promise.all([
    env.DB.prepare(
      "SELECT id, entry_type, season_number, entry_number, title, synopsis, sort_order, published_at " +
      "FROM catalog_entries WHERE catalog_item_id = ? AND status = 'published' " +
      "ORDER BY sort_order ASC, season_number ASC, entry_number ASC LIMIT 500"
    ).bind(item.id).all(),
    env.DB.prepare(
      "SELECT id, catalog_entry_id, quality_label, container, source_kind, mime_type, duration_ms, " +
      "COALESCE(ingested_file_size_bytes, file_size_bytes) AS file_size_bytes, status, ingestion_status, " +
      "telegram_chat_id, telegram_message_id " +
      "FROM media_assets WHERE catalog_item_id = ? AND status = 'ready' AND ingestion_status = 'imported' " +
      "ORDER BY catalog_entry_id, quality_label"
    ).bind(item.id).all()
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

async function adminCatalog(request, env, user, path, method) {
  // Allocate a draft in a numbered collection. A single INSERT ... SELECT
  // computes the next number and inserts it in the same SQLite statement.
  if (method === "POST" && path === "/v1/admin/catalog/slots") {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch {
      return reply(request, env, { error: "invalid_request_body" }, 400);
    }
    const type = body.type;
    if (type !== "episodes" && type !== "manga") return reply(request, env, { error: "invalid_type" }, 400);
    const entryType = type === "episodes" ? "episode" : "chapter";
    const parentType = type === "episodes" ? "series" : "manga";
    const slug = type === "episodes" ? "conan-episodes" : "conan-manga";
    const floor = type === "episodes" ? 1225 : 1000;
    const parent = await env.DB.prepare(
      "SELECT id FROM catalog_items WHERE slug = ? AND content_type = ? LIMIT 1"
    ).bind(slug, parentType).first();
    if (!parent) return reply(request, env, { error: "numbered_parent_not_found" }, 404);
    const requested = body.number;
    if (requested != null && (!Number.isSafeInteger(requested) || requested < 1 || requested > 999999999)) {
      return reply(request, env, { error: "invalid_number" }, 400);
    }
    const existing = requested == null ? null : await env.DB.prepare(
      "SELECT id, entry_number, title, synopsis, status FROM catalog_entries WHERE catalog_item_id = ? AND entry_type = ? AND entry_number = ? LIMIT 1"
    ).bind(parent.id, entryType, requested).first();
    if (existing) return reply(request, env, { entry: existing, existing: true });
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    // Titles are generated from the selected number, including the automatic case.
    const prefix = type === "episodes" ? "الحلقة " : "الفصل ";
    try {
      const result = await env.DB.prepare(
        "INSERT INTO catalog_entries (id, catalog_item_id, entry_type, season_number, entry_number, title, sort_order, status, created_at, updated_at) " +
        "SELECT ?, ?, ?, ?, n, ? || n, n, 'draft', ?, ? FROM " +
        "(SELECT COALESCE(?, MAX(?, COALESCE(MAX(entry_number), 0)) + 1) AS n FROM catalog_entries WHERE catalog_item_id = ? AND entry_type = ?)"
      ).bind(id, parent.id, entryType, type === "episodes" ? 1 : null, prefix, now, now, requested ?? null, floor, parent.id, entryType).run();
      if (!result.success) return reply(request, env, { error: "slot_allocation_conflict" }, 409);
    } catch {
      return reply(request, env, { error: "slot_allocation_conflict" }, 409);
    }
    const entry = await env.DB.prepare(
      "SELECT id, entry_number, title, synopsis, status FROM catalog_entries WHERE id = ? LIMIT 1"
    ).bind(id).first();
    await audit(env, user.id, "catalog.slot.created", "catalog_entry", id, { type, number: entry?.entry_number });
    return reply(request, env, { entry, existing: false }, 201);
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
      if (!["news", "post"].includes(item.content_type)) {
        const media = await env.DB.prepare(
          "SELECT id FROM media_assets WHERE catalog_item_id = ? AND status = 'ready' AND ingestion_status = 'imported' LIMIT 1"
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
      "SELECT id FROM media_assets WHERE catalog_entry_id = ? AND status = 'ready' AND ingestion_status = 'imported' LIMIT 1"
    ).bind(id).first();
    if (!media) return reply(request, env, { error: "ingested_media_required" }, 409);
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE catalog_entries SET status = 'published', published_at = COALESCE(published_at, ?), updated_at = ? WHERE id = ?"
    ).bind(now, now, id).run();
    await audit(env, user.id, "catalog.entry.published", "catalog_entry", id);
    return reply(request, env, { id, status: "published" });
  }

  // Remove an entry from the public catalog without destroying its media or audit history.
  const entryArchiveMatch = path.match(/^\/v1\/admin\/catalog\/entries\/([a-f0-9-]{36})\/archive$/i);
  if (method === "POST" && entryArchiveMatch) {
    if (!allowed(user, "catalog.manage")) return reply(request, env, { error: "forbidden" }, 403);
    const id = entryArchiveMatch[1];
    const existing = await env.DB.prepare("SELECT id FROM catalog_entries WHERE id = ? LIMIT 1").bind(id).first();
    if (!existing) return reply(request, env, { error: "catalog_entry_not_found" }, 404);
    await env.DB.prepare("UPDATE catalog_entries SET status = 'archived', updated_at = ? WHERE id = ?")
      .bind(new Date().toISOString(), id).run();
    await audit(env, user.id, "catalog.entry.archived", "catalog_entry", id);
    return reply(request, env, { id, status: "archived" });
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

  const entryMatch = path.match(/^\/v1\/admin\/catalog\/items\/([a-f0-9-]{36})\/entries$/i);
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
      "i.title AS item_title, i.content_type, e.title AS entry_title " +
      "FROM upload_requests r JOIN catalog_items i ON i.id = r.catalog_item_id " +
      "LEFT JOIN catalog_entries e ON e.id = r.catalog_entry_id WHERE r.id = ? LIMIT 1"
    ).bind(id).first();
    if (!row) return reply(request, env, { error: "upload_request_not_found" }, 404);
    const assets = await env.DB.prepare(
      "SELECT id, quality_label, container, source_kind, mime_type, file_name, duration_ms, file_size_bytes, status, telegram_message_id, created_at " +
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
      "i.title AS item_title, e.title AS entry_title " +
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

async function publicNews(request, env, url) {
  const cursorValue = url.searchParams.get("cursor");
  const cursor = cursorValue ? cursorDecode(cursorValue) : null;
  if (cursorValue && !cursor) return reply(request, env, { error: "invalid_cursor" }, 400);
  const rows = await env.DB.prepare(
    "SELECT id, slug, title, synopsis, poster_url, published_at FROM catalog_items " +
    "WHERE status = 'published' AND content_type = 'news' " +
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

async function adminNewsWorkflow(request, env, user, path, method) {
  if (method === "GET" && path === "/v1/admin/news/submissions") {
    if (!allowed(user, "news.write")) return reply(request, env, { error: "forbidden" }, 403);
    const rows = await env.DB.prepare(
      "SELECT n.id, n.upload_request_id, n.title, n.content, n.status, n.submitted_by_username, n.created_at, " +
      "i.id AS catalog_item_id, i.title AS draft_title, i.slug " +
      "FROM news_submissions n JOIN upload_requests r ON r.id = n.upload_request_id " +
      "JOIN catalog_items i ON i.id = r.catalog_item_id " +
      "ORDER BY n.created_at DESC LIMIT 20"
    ).all();
    return reply(request, env, { items: rows.results || [], page_size: 20 });
  }

  const verifyMatch = path.match(/^\\/v1\\/admin\\/news\\/submissions\\/([a-f0-9-]{36})\\/verify$/i);
  if (method === "POST" && verifyMatch) {
    if (!allowed(user, "news.write")) return reply(request, env, { error: "forbidden" }, 403);
    let body;
    try { body = await bodyJson(request); } catch { return reply(request, env, { error: "invalid_request_body" }, 400); }
    const title = typeof body.title === "string" ? body.title.trim() : "";
    const content = typeof body.content === "string" ? body.content.trim() : "";
    if (!validText(title, 180) || !validText(content, 12000, 1)) return reply(request, env, { error: "invalid_news_content" }, 400);
    const id = verifyMatch[1];
    const row = await env.DB.prepare("SELECT id, status FROM news_submissions WHERE id = ? LIMIT 1").bind(id).first();
    if (!row || !["approved", "verified"].includes(row.status)) return reply(request, env, { error: "approved_news_submission_required" }, 409);
    const now = new Date().toISOString();
    await env.DB.prepare(
      "UPDATE news_submissions SET title = ?, content = ?, status = 'verified', verified_by = ?, verified_at = ?, updated_at = ? WHERE id = ?"
    ).bind(title, content, user.id, now, now, id).run();
    await audit(env, user.id, "news.submission.verified", "news_submission", id);
    return reply(request, env, { id, status: "verified" });
  }

  const publishMatch = path.match(/^\\/v1\\/admin\\/news\\/submissions\\/([a-f0-9-]{36})\\/publish$/i);
  if (method === "POST" && publishMatch) {
    if (!allowed(user, "news.write")) return reply(request, env, { error: "forbidden" }, 403);
    const id = publishMatch[1];
    const row = await env.DB.prepare(
      "SELECT n.id, n.upload_request_id, n.title, n.content, n.status, r.catalog_item_id " +
      "FROM news_submissions n JOIN upload_requests r ON r.id = n.upload_request_id WHERE n.id = ? LIMIT 1"
    ).bind(id).first();
    if (!row || row.status !== "verified") return reply(request, env, { error: "verified_news_required" }, 409);
    const now = new Date().toISOString();
    await env.DB.batch([
      env.DB.prepare(
        "UPDATE catalog_items SET title = ?, synopsis = ?, status = 'published', published_at = COALESCE(published_at, ?), updated_at = ? " +
        "WHERE id = ? AND content_type = 'news' AND status = 'draft'"
      ).bind(row.title, row.content, now, now, row.catalog_item_id),
      env.DB.prepare(
        "UPDATE news_submissions SET status = 'published', published_by = ?, published_at = ?, updated_at = ? WHERE id = ? AND status = 'verified'"
      ).bind(user.id, now, now, id),
      env.DB.prepare("UPDATE upload_requests SET status = 'completed', updated_at = ? WHERE id = ?")
        .bind(now, row.upload_request_id)
    ]);
    const published = await env.DB.prepare("SELECT status FROM catalog_items WHERE id = ? LIMIT 1").bind(row.catalog_item_id).first();
    if (published?.status !== "published") return reply(request, env, { error: "news_publish_conflict" }, 409);
    await audit(env, user.id, "news.submission.published", "news_submission", id, { catalog_item_id: row.catalog_item_id });
    return reply(request, env, { id, catalog_item_id: row.catalog_item_id, status: "published" });
  }
  return null;
}

export async function handleCatalogRoute(request, env, user = null) {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method.toUpperCase();

  if (method === "GET" && path === "/v1/news") {
    return publicNews(request, env, url);
  }
  if (method === "GET" && (path === "/v1/catalog" || path.startsWith("/v1/catalog/"))) {
    return publicCatalog(request, env, path, url);
  }

  if (!user) return reply(request, env, { error: "unauthorized" }, 401);
  const catalogResponse = await adminCatalog(request, env, user, path, method);
  if (catalogResponse) return catalogResponse;
  const newsResponse = await adminNewsWorkflow(request, env, user, path, method);
  if (newsResponse) return newsResponse;
  const uploadResponse = await adminUploads(request, env, user, path, method);
  if (uploadResponse) return uploadResponse;
  return reply(request, env, { error: "not_found" }, 404);
}
