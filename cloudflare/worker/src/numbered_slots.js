// Public numbered catalog. Slots are virtual: no draft rows or media are exposed.
export async function publicNumberedSlots(request, env, url) {
  const type = url.searchParams.get("type");
  if (type !== "episodes" && type !== "manga") {
    return Response.json({ error: "invalid_type" }, { status: 400 });
  }
  const raw = url.searchParams.get("start") || "1";
  if (!/^[1-9][0-9]{0,8}$/.test(raw)) {
    return Response.json({ error: "invalid_start" }, { status: 400 });
  }
  const start = Number(raw);
  const entryType = type === "episodes" ? "episode" : "chapter";
  const parentType = type === "episodes" ? "series" : "manga";
  const slug = type === "episodes" ? "conan-episodes" : "conan-manga";
  const minimum = type === "episodes" ? 1225 : 1000;
  const maximum = await env.DB.prepare(
    "SELECT MAX(e.entry_number) AS n FROM catalog_entries e JOIN catalog_items i ON i.id = e.catalog_item_id " +
    "WHERE i.slug = ? AND i.content_type = ? AND e.entry_type = ?"
  ).bind(slug, parentType, entryType).first();
  // Include existing numbers beyond the initial range, but never expose draft metadata.
  const total = Math.max(minimum, Number(maximum?.n) || 0);
  const rows = await env.DB.prepare(
    "SELECT e.id, e.entry_number, e.title, e.synopsis, i.slug AS parent_slug " +
    "FROM catalog_entries e JOIN catalog_items i ON i.id = e.catalog_item_id " +
    "WHERE i.slug = ? AND i.content_type = ? AND i.status = 'published' " +
    "AND e.entry_type = ? AND e.status = 'published' AND e.entry_number >= ? AND e.entry_number < ? " +
    "AND EXISTS (SELECT 1 FROM media_assets m WHERE m.catalog_entry_id = e.id " +
    "AND m.status IN ('pending', 'ready') AND ((m.status = 'ready' AND m.ingestion_status = 'imported') OR EXISTS (" +
    "SELECT 1 FROM upload_requests ur JOIN telegram_upload_approvals ua ON ua.upload_request_id = ur.id " +
    "WHERE ur.id = m.upload_request_id))) " +
    "ORDER BY e.entry_number ASC, e.updated_at DESC"
  ).bind(slug, parentType, entryType, start, start + 20).all();
  const published = new Map();
  for (const row of rows.results || []) {
    if (!published.has(row.entry_number)) published.set(row.entry_number, row);
  }
  const items = [];
  for (let n = start; n <= total && n < start + 20; n++) {
    const entry = published.get(n);
    items.push(entry
      ? { number: n, state: "published", entry }
      : { number: n, state: "empty" });
  }
  return Response.json({ items, total, next_start: start + 20 <= total ? start + 20 : null },
    { headers: { "cache-control": "no-store" } });
}
