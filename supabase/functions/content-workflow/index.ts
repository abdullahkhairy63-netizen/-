import { createClient } from "npm:@supabase/supabase-js@2";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
});
const kinds = new Set(["episode", "chapter", "news", "movie", "special", "ova", "event"]);
async function telegram(token: string, method: string, payload: Record<string, unknown>) {
  const response = await fetch(`https://api.telegram.org/bot${token}/${method}`, {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(payload),
  });
  const result = await response.json().catch(() => null);
  if (!response.ok || result?.ok !== true) throw new Error("telegram_api_error");
  return result.result;
}
function mediaType(row: Record<string, any>, kind: string): "video" | "manga_page" | "image" | null {
  const sourceKind = String(row.media_kind ?? "");
  const metadata = row.media_metadata ?? {};
  const mime = String(metadata.mime_type ?? "").toLowerCase();
  const name = String(metadata.file_name ?? "").toLowerCase();
  const isVideo = sourceKind === "video" || (sourceKind === "document" &&
    (mime.startsWith("video/") || /\.(mp4|mkv|mov|webm|m4v)$/i.test(name)));
  if (kind === "episode" || kind === "movie" || kind === "special" || kind === "ova" || kind === "event" || kind === "video") {
    return isVideo ? "video" : null;
  }
  if (kind === "chapter") return sourceKind === "photo" || mime.startsWith("image/") ? "manga_page" : null;
  if (kind === "news") return sourceKind === "photo" || mime.startsWith("image/") ? "image" : null;
  return null;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !serviceKey) return json({ error: "service_not_configured" }, 503);
  const authHeader = req.headers.get("authorization") ?? "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7) : "";
  if (!token) return json({ error: "unauthorized" }, 401);

  let body: Record<string, any>;
  try {
    const raw = await req.text();
    if (new TextEncoder().encode(raw).length > 16 * 1024) return json({ error: "payload_too_large" }, 413);
    body = JSON.parse(raw);
  } catch { return json({ error: "invalid_json" }, 400); }

  const db = createClient(url, serviceKey, { auth: { persistSession: false, autoRefreshToken: false } });
  const { data: auth, error: authError } = await db.auth.getUser(token);
  if (authError || !auth.user) return json({ error: "unauthorized" }, 401);
  const { data: actor, error: actorError } = await db.from("staff_accounts")
    .select("id,username,role,active").eq("id", auth.user.id).maybeSingle();
  if (actorError || !actor || actor.active !== true) return json({ error: "staff_inactive" }, 403);

  const action = String(body.action ?? "");
  const canSubmit = ["owner", "administrator", "editor"].includes(actor.role);
  const canReview = ["owner", "administrator", "editor"].includes(actor.role);
  const canPublish = ["owner", "administrator"].includes(actor.role);
  if (action === "create_request") {
    if (!canSubmit) return json({ error: "forbidden" }, 403);
    const kind = String(body.kind ?? "");
    if (!kinds.has(kind)) return json({ error: "invalid_content_kind" }, 400);
    const { data: storage, error: storageError } = await db.from("telegram_storage_config")
      .select("chat_id,bot_verified_at").eq("singleton", true).maybeSingle();
    if (storageError || !storage?.chat_id || !storage.bot_verified_at) return json({ error: "storage_channel_not_ready" }, 409);
    const botToken = Deno.env.get("TELEGRAM_BOT_TOKEN") ?? "";
    if (!botToken) return json({ error: "telegram_bot_not_configured" }, 503);

    let itemId = "";
    let entryId: string | null = null;
    let slotLabel = "";
    if (kind === "episode" || kind === "chapter") {
      const number = Number(body.entry_number);
      const maximum = kind === "episode" ? 1225 : 1000;
      if (!Number.isSafeInteger(number) || number < 1 || number > maximum) return json({ error: "invalid_entry_number" }, 400);
      const slug = kind === "episode" ? "conan-episodes" : "conan-manga";
      const { data: parent, error: parentError } = await db.from("catalog_items")
        .select("id,title").eq("slug", slug).maybeSingle();
      if (parentError || !parent) return json({ error: "catalog_root_missing" }, 503);
      itemId = parent.id;
      const entryType = kind === "episode" ? "episode" : "chapter";
      let entryQuery = db.from("catalog_entries").select("id,title")
        .eq("catalog_item_id", itemId).eq("entry_type", entryType).eq("entry_number", number).limit(1);
      if (kind === "episode") entryQuery = entryQuery.eq("season_number", 1);
      const { data: existing, error: entryError } = await entryQuery.maybeSingle();
      if (entryError) return json({ error: "catalog_entry_read_failed" }, 500);
      if (existing) entryId = existing.id;
      else {
        const id = crypto.randomUUID();
        const { error } = await db.from("catalog_entries").insert({
          id, catalog_item_id: itemId, entry_type: entryType,
          season_number: kind === "episode" ? 1 : null, entry_number: number,
          title: kind === "episode" ? `الحلقة ${number}` : `الفصل ${number}`,
          sort_order: number, status: "draft", created_at: new Date().toISOString(),
          updated_at: new Date().toISOString(),
        });
        if (error) return json({ error: "catalog_entry_create_failed" }, 500);
        entryId = id;
      }
      slotLabel = kind === "episode" ? `الحلقة ${number}` : `الفصل ${number}`;
    } else {
      const title = String(body.title ?? (kind === "news" ? "خبر جديد" : kind === "movie" ? "فيلم جديد" : kind === "event" ? "حدث جديد" : "محتوى جديد")).trim().slice(0, 180);
      const id = crypto.randomUUID();
      const slug = `${kind}-${Date.now()}-${crypto.randomUUID().slice(0, 8)}`;
      const contentType = kind === "video" ? "special" : kind;
      const { error } = await db.from("catalog_items").insert({
        id, content_type: contentType, slug, title, synopsis: "", status: "draft",
        created_by: actor.id, created_at: new Date().toISOString(), updated_at: new Date().toISOString(),
      });
      if (error) return json({ error: "catalog_item_create_failed" }, 500);
      itemId = id;
      slotLabel = title;
    }

    const prompt = [
      "طلب إضافة محتوى — المتحري الصغير",
      `النوع: ${kind}`,
      `الخانة: ${slotLabel}`,
      "ارفع الملفات كرد مباشر على هذه الرسالة. ارفع الجودات المتاحة فقط؛ لن نفترض وجود جودة غير مرفوعة.",
      "بعد اكتمال الرفع، ستراجع الإدارة المحتوى من داخل التطبيق.",
    ].join("\n");
    let sent: Record<string, any>;
    try {
      sent = await telegram(botToken, "sendMessage", { chat_id: storage.chat_id, text: prompt }) as Record<string, any>;
    } catch { return json({ error: "telegram_request_send_failed" }, 502); }

    const requestId = crypto.randomUUID();
    const { error: requestError } = await db.from("content_workflow.requests").insert({
      id: requestId, catalog_item_id: itemId, catalog_entry_id: entryId, kind,
      expected_qualities: [], telegram_chat_id: storage.chat_id,
      telegram_request_message_id: sent.message_id, status: "pending",
    });
    if (requestError) {
      await telegram(botToken, "deleteMessage", { chat_id: storage.chat_id, message_id: sent.message_id }).catch(() => null);
      return json({ error: "content_request_save_failed" }, 500);
    }
    return json({ ok: true, request_id: requestId, request_message_id: sent.message_id, slot: slotLabel });
  }

  if (action === "list_requests") {
    if (!canReview) return json({ error: "forbidden" }, 403);
    const { data: requests, error } = await db.from("content_workflow.requests")
      .select("id,catalog_item_id,catalog_entry_id,kind,status,created_at,telegram_request_message_id")
      .order("created_at", { ascending: false }).limit(50);
    if (error) return json({ error: "requests_read_failed" }, 500);
    const itemIds = [...new Set((requests ?? []).map((r: any) => r.catalog_item_id))];
    const entryIds = [...new Set((requests ?? []).map((r: any) => r.catalog_entry_id).filter(Boolean))];
    const requestIds = (requests ?? []).map((r: any) => r.id);
    const [items, entries, submissions] = await Promise.all([
      itemIds.length ? db.from("catalog_items").select("id,title").in("id", itemIds) : Promise.resolve({ data: [], error: null }),
      entryIds.length ? db.from("catalog_entries").select("id,title,entry_number").in("id", entryIds) : Promise.resolve({ data: [], error: null }),
      requestIds.length ? db.from("content_workflow.submissions").select("id,request_id,title,content,quality_label,file_size_bytes,media_kind,media_metadata,status,telegram_message_id").in("request_id", requestIds).order("created_at", { ascending: true }) : Promise.resolve({ data: [], error: null }),
    ]);
    if (items.error || entries.error || submissions.error) return json({ error: "request_details_read_failed" }, 500);
    const itemMap = new Map((items.data ?? []).map((r: any) => [r.id, r.title]));
    const entryMap = new Map((entries.data ?? []).map((r: any) => [r.id, r]));
    const grouped = new Map<string, any[]>();
    for (const row of submissions.data ?? []) grouped.set(row.request_id, [...(grouped.get(row.request_id) ?? []), row]);
    return json({ items: (requests ?? []).map((r: any) => ({
      ...r, item_title: itemMap.get(r.catalog_item_id) ?? "",
      entry: r.catalog_entry_id ? entryMap.get(r.catalog_entry_id) ?? null : null,
      submissions: grouped.get(r.id) ?? [],
    })) });
  }

  if (action === "decide_request" || action === "verify_request" || action === "publish_request") {
    const requestId = String(body.request_id ?? "");
    const { data: request, error } = await db.from("content_workflow.requests")
      .select("*").eq("id", requestId).maybeSingle();
    if (error || !request) return json({ error: "request_not_found" }, 404);
    const now = new Date().toISOString();

    if (action === "decide_request") {
      if (!canReview) return json({ error: "forbidden" }, 403);
      const approve = body.approve === true;
      if (approve && !["pending", "collecting"].includes(request.status)) return json({ error: "invalid_request_state" }, 409);
      const { data: rows, error: subError } = await db.from("content_workflow.submissions")
        .select("id").eq("request_id", requestId).eq("status", "pending");
      if (subError) return json({ error: "submissions_read_failed" }, 500);
      if (approve && (!rows || rows.length === 0)) return json({ error: "no_submissions" }, 409);
      const nextStatus = approve ? "approved" : "rejected";
      const { error: subUpdateError } = await db.from("content_workflow.submissions")
        .update({ status: nextStatus, updated_at: now }).eq("request_id", requestId).eq("status", "pending");
      if (subUpdateError) return json({ error: "submissions_update_failed" }, 500);
      const { error: reqUpdateError } = await db.from("content_workflow.requests")
        .update({ status: nextStatus, updated_at: now }).eq("id", requestId);
      if (reqUpdateError) return json({ error: "request_update_failed" }, 500);
      return json({ ok: true, status: nextStatus });
    }

    if (action === "verify_request") {
      if (!canPublish || request.status !== "approved") return json({ error: "invalid_request_state" }, 409);
      const { data: rows, error: subError } = await db.from("content_workflow.submissions")
        .select("id,media_kind,media_metadata").eq("request_id", requestId).eq("status", "approved");
      if (subError || !rows?.length) return json({ error: "no_approved_submissions" }, 409);
      if (request.kind !== "news" && !rows.some((r: any) => mediaType(r, request.kind) !== null)) {
        return json({ error: "no_usable_media" }, 409);
      }
      const { error: subUpdateError } = await db.from("content_workflow.submissions")
        .update({ status: "verified", updated_at: now }).eq("request_id", requestId).eq("status", "approved");
      if (subUpdateError) return json({ error: "submissions_update_failed" }, 500);
      const { error: reqUpdateError } = await db.from("content_workflow.requests")
        .update({ status: "verified", updated_at: now }).eq("id", requestId);
      if (reqUpdateError) return json({ error: "request_update_failed" }, 500);
      return json({ ok: true, status: "verified" });
    }

    if (!canPublish || request.status !== "verified") return json({ error: "invalid_request_state" }, 409);
    const { data: verified, error: verifiedError } = await db.from("content_workflow.submissions")
      .select("*").eq("request_id", requestId).eq("status", "verified").order("created_at", { ascending: true });
    if (verifiedError || !verified?.length) return json({ error: "no_verified_submissions" }, 409);

    if (request.kind === "news") {
      const textSubmission = verified.find((r: any) => String(r.content ?? "").trim().length > 0);
      if (!textSubmission) return json({ error: "news_text_required" }, 409);
      const { error: itemError } = await db.from("catalog_items").update({
        title: String(textSubmission.title || "خبر جديد").slice(0, 180),
        synopsis: String(textSubmission.content || "").slice(0, 12000),
        status: "published", published_at: now, updated_at: now,
      }).eq("id", request.catalog_item_id);
      if (itemError) return json({ error: "news_publish_failed" }, 500);
    } else {
      const mediaRows = verified.map((row: any, index: number) => ({
        id: crypto.randomUUID(),
        catalog_item_id: request.catalog_entry_id ? null : request.catalog_item_id,
        catalog_entry_id: request.catalog_entry_id,
        media_kind: mediaType(row, request.kind),
        quality_label: row.quality_label,
        telegram_chat_id: row.telegram_chat_id,
        telegram_message_id: row.telegram_message_id,
        page_number: request.kind === "chapter" ? index + 1 : null,
        status: "approved",
      })).filter((row: any) => row.media_kind !== null);
      if (!mediaRows.length) return json({ error: "no_publishable_media" }, 409);
      const { error: mediaError } = await db.from("catalog_media").insert(mediaRows);
      if (mediaError) return json({ error: "media_publish_failed" }, 500);
      if (request.catalog_entry_id) {
        const { error: entryError } = await db.from("catalog_entries").update({
          status: "published", published_at: now, updated_at: now,
        }).eq("id", request.catalog_entry_id);
        if (entryError) return json({ error: "entry_publish_failed" }, 500);
      } else {
        const { error: itemError } = await db.from("catalog_items").update({
          status: "published", published_at: now, updated_at: now,
        }).eq("id", request.catalog_item_id);
        if (itemError) return json({ error: "item_publish_failed" }, 500);
      }
    }
    const { error: reqUpdateError } = await db.from("content_workflow.requests")
      .update({ status: "published", updated_at: now }).eq("id", requestId);
    if (reqUpdateError) return json({ error: "request_update_failed" }, 500);
    return json({ ok: true, status: "published" });
  }

  return json({ error: "unknown_action" }, 400);
});
