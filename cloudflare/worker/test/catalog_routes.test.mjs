import test from "node:test";
import assert from "node:assert/strict";
import { handleCatalogRoute } from "../src/catalog_routes.js";

test("public news returns published posts with automatic 72-hour new badges", async () => {
  const recent = new Date(Date.now() - 60 * 60 * 1000).toISOString();
  const old = new Date(Date.now() - 5 * 24 * 60 * 60 * 1000).toISOString();
  let sql = "";
  const env = {
    DB: {
      prepare(statement) {
        sql = statement;
        return {
          bind: (...args) => {
            assert.equal(args.at(-1), 21);
            return { all: async () => ({ results: [
              { id: "news-new", slug: "new-story", title: "خبر جديد", synopsis: "تفاصيل", published_at: recent },
              { id: "news-old", slug: "old-story", title: "خبر قديم", synopsis: "تفاصيل قديمة", published_at: old }
            ] }) };
          }
        };
      }
    }
  };
  const response = await handleCatalogRoute(new Request("https://api.example/v1/news"), env);
  assert.equal(response.status, 200);
  assert.match(sql, /status = 'published' AND content_type = 'news'/);
  const result = await response.json();
  assert.equal(result.items[0].is_new, true);
  assert.equal(result.items[1].is_new, false);
  assert.equal(result.items[0].slug, "new-story");
  assert.equal(result.page_size, 20);
});

test("public news rejects malformed pagination cursors", async () => {
  const response = await handleCatalogRoute(new Request("https://api.example/v1/news?cursor=not-a-cursor"), {
    DB: { prepare: () => { throw new Error("invalid cursor must stop before database access"); } }
  });
  assert.equal(response.status, 400);
  assert.deepEqual(await response.json(), { error: "invalid_cursor" });
});


test("viewer episode catalog exposes only fully imported media for in-app episodes", async () => {
  const { handleCatalogRoute } = await import("../src/catalog_routes.js");
  let sql = "";
  const env = {
    DB: {
      prepare(statement) {
        sql = statement;
        return { bind: (...values) => ({
          all: async () => {
            assert.equal(values.at(-1), 21);
            return { results: [] };
          }
        }) };
      }
    }
  };
  const request = new Request("https://teleconnect.example.workers.dev/v1/catalog/episodes");
  const response = await handleCatalogRoute(request, env, null);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { items: [], next_cursor: null, page_size: 20 });
  assert.match(sql, /m\.status = 'ready' AND m\.ingestion_status = 'imported'/);
  assert.match(sql, /e\.entry_type = 'episode'/);
  assert.match(sql, /i\.status = 'published'/);
  assert.doesNotMatch(sql, /telegram_upload_approvals/);
});

test("authorized staff can list existing Conan entries before requesting uploads", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return {
          bind: (...values) => ({
            first: async () => ({ id: values[0] }),
            all: async () => ({
              results: [{
                id: "episode-1",
                entry_type: "episode",
                season_number: 1,
                entry_number: 1,
                title: "الحلقة 1",
                status: "draft"
              }]
            })
          })
        };
      }
    }
  };
  const parentId = "11111111-1111-4111-8111-111111111111";
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/items/" + parentId + "/entries"),
    env,
    { id: "staff-1", role: "editor" }
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.items.length, 1);
  assert.equal(result.items[0].entry_number, 1);
  assert.equal(result.page_size, 100);
  assert.ok(statements[1].includes("ORDER BY COALESCE(season_number, 0)"));
});

test("viewers cannot list unpublished admin catalog entries", async () => {
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/items/11111111-1111-4111-8111-111111111111/entries"),
    { DB: { prepare: () => { throw new Error("unauthorized request must stop before database access"); } } },
    { id: "viewer-1", role: "viewer" }
  );
  assert.equal(response.status, 403);
  assert.deepEqual(await response.json(), { error: "forbidden" });
});


test("legacy episode catalogue includes bot-routed episodes without uploaded media", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return {
          bind: (...values) => ({
            all: async () => statement.includes("FROM catalog_entries e")
              ? { results: [{
                  id: "legacy-episode",
                  catalog_item_id: "conan",
                  entry_number: 1122,
                  season_number: 1,
                  title: "الحلقة 1122",
                  parent_slug: "detective-conan",
                  playback_route: "legacy_bot",
                  legacy_bot_link: "https://t.me/ConanBot?start=ep1122"
                }] }
              : { results: [] }
          })
        };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/catalog/episodes"),
    env
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.items.length, 1);
  assert.equal(result.items[0].playback_route, "legacy_bot");
  assert.equal(result.items[0].legacy_bot_link, "https://t.me/ConanBot?start=ep1122");
  assert.match(statements[0], /legacy_cutoff/);
  assert.match(statements[0], /OR e\.entry_number <=/);
});

test("catalog managers can update the remote legacy episode cutoff", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return { bind: (...values) => ({
          run: async () => ({ meta: { changes: 1 } }),
          first: async () => ({ legacy_cutoff: 1122, updated_at: "now" })
        }) };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/routing", {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ legacy_cutoff: 1100 })
    }),
    env,
    { id: "owner-1", role: "owner" }
  );
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { legacy_cutoff: 1100, updated: true });
  assert.match(statements[0], /ON CONFLICT\(singleton\) DO UPDATE/);
});

test("viewers cannot change the legacy episode cutoff", async () => {
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/routing", {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ legacy_cutoff: 1100 })
    }),
    { DB: { prepare: () => { throw new Error("forbidden request must stop before database access"); } } },
    { id: "viewer-1", role: "viewer" }
  );
  assert.equal(response.status, 403);
  assert.deepEqual(await response.json(), { error: "forbidden" });
});

test("catalog managers can replace or clear a legacy Telegram deep link", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return { bind: (...values) => ({
          first: async () => ({ id: values[0], entry_type: "episode", parent_slug: "detective-conan" }),
          run: async () => ({ meta: { changes: 1 } })
        }) };
      }
    }
  };
  const id = "11111111-1111-4111-8111-111111111111";
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/entries/" + id + "/legacy-link", {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ legacy_bot_link: "https://t.me/ConanBot?start=ep10" })
    }),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.legacy_bot_link, "https://t.me/ConanBot?start=ep10");
  assert.match(statements[1], /UPDATE catalog_entries SET legacy_bot_link/);
});

test("legacy Telegram deep links reject non-Telegram or non-start URLs", async () => {
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/entries/11111111-1111-4111-8111-111111111111/legacy-link", {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ legacy_bot_link: "https://example.com/episode/10" })
    }),
    { DB: { prepare: () => { throw new Error("invalid URL must stop before database access"); } } },
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 400);
  assert.deepEqual(await response.json(), { error: "invalid_legacy_bot_link" });
});


test("catalog managers can assign an external HTTPS playback source after the legacy cutoff", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return {
          first: async () => ({ legacy_cutoff: 1122 }),
          bind: (...values) => ({
            first: async () => ({ id: values[0], entry_type: "episode", entry_number: 1123, parent_slug: "detective-conan" }),
            run: async () => ({ meta: { changes: 1 } })
          })
        };
      }
    }
  };
  const id = "22222222-2222-4222-8222-222222222222";
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/entries/" + id + "/video-source", {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ external_playback_url: "https://cdn.example/video/1123.m3u8" })
    }),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.external_playback_url, "https://cdn.example/video/1123.m3u8");
  assert.ok(statements.some(statement => statement.includes("UPDATE catalog_entries SET external_playback_url")));
});

test("external playback URLs cannot override episodes still routed to the legacy bot", async () => {
  const env = {
    DB: {
      prepare(statement) {
        return {
          first: async () => ({ legacy_cutoff: 1122 }),
          bind: (...values) => ({
            first: async () => ({ id: values[0], entry_type: "episode", entry_number: 1122, parent_slug: "detective-conan" }),
            run: async () => ({ meta: { changes: 1 } })
          })
        };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/entries/22222222-2222-4222-8222-222222222222/video-source", {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ external_playback_url: "https://cdn.example/video/1122.m3u8" })
    }),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 409);
  assert.deepEqual(await response.json(), { error: "legacy_route_active" });
});


test("public Conan episode catalogue caps requested page size at 100", async () => {
  let sql = "";
  let lastBind = 0;
  const env = {
    DB: {
      prepare(statement) {
        sql = statement;
        return { bind: (...values) => {
          lastBind = values.at(-1);
          return { all: async () => ({ results: [] }) };
        } };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/catalog/episodes?limit=500"),
    env
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.page_size, 100);
  assert.equal(lastBind, 101);
  assert.match(sql, /legacy_cutoff/);
});


test("catalog manager can bootstrap legacy Conan episode slots up to the remote cutoff", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return {
          first: async () => statement.includes("catalog_routing_settings")
            ? { legacy_cutoff: 1122 }
            : statement.includes("catalog_items")
              ? { id: "conan-series", status: "draft" }
              : null,
          bind: (...values) => ({
            run: async () => ({
              meta: { changes: statement.includes("WITH RECURSIVE") ? 1122 : 1 },
              values
            })
          })
        };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/conan/legacy-episodes/bootstrap", { method: "POST" }),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.legacy_cutoff, 1122);
  assert.equal(result.created_entries, 1122);
  assert.equal(result.idempotent, true);
  assert.ok(statements.some(statement => statement.includes("INSERT OR IGNORE INTO catalog_entries")));
});

test("viewers cannot bootstrap legacy Conan episode slots", async () => {
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/conan/legacy-episodes/bootstrap", { method: "POST" }),
    { DB: { prepare: () => { throw new Error("forbidden request must stop before database access"); } } },
    { id: "viewer-1", role: "viewer" }
  );
  assert.equal(response.status, 403);
  assert.deepEqual(await response.json(), { error: "forbidden" });
});


test("public Conan episode pagination uses ascending numeric episode order", async () => {
  const cursor = btoa("1122~episode-1122").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  let sql = "";
  let values = [];
  const env = {
    DB: {
      prepare(statement) {
        sql = statement;
        return { bind: (...args) => {
          values = args;
          return { all: async () => ({ results: [] }) };
        } };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/catalog/episodes?limit=100&cursor=" + cursor),
    env
  );
  assert.equal(response.status, 200);
  assert.deepEqual(values.slice(0, 4), [1122, 1122, 1122, "episode-1122"]);
  assert.equal(values[4], 101);
  assert.match(sql, /ORDER BY e\.entry_number ASC, e\.id ASC/);
});


test("upload request listing exposes Telegram approval and received-media count", async () => {
  let sql = "";
  const env = {
    DB: {
      prepare(statement) {
        sql = statement;
        return { bind: () => ({ all: async () => ({ results: [{
          id: "request-1",
          catalog_entry_id: "entry-1",
          telegram_approved: 1,
          received_media_count: 3
        }] }) }) };
      }
    }
  };
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/upload-requests"),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(result.items[0].telegram_approved, 1);
  assert.equal(result.items[0].received_media_count, 3);
  assert.match(sql, /telegram_upload_approvals/);
  assert.match(sql, /received_media_count/);
});

test("publishing requires every requested quality to be indexed and imported", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return {
          bind: (...values) => ({
            first: async () => statement.includes("SELECT id, catalog_item_id, entry_type")
              ? { id: values[0], catalog_item_id: "conan-series", entry_type: "episode", status: "draft" }
              : { id: "request-1" },
            run: async () => ({ meta: { changes: 1 } })
          })
        };
      }
    }
  };
  const id = "33333333-3333-4333-8333-333333333333";
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/entries/" + id + "/publish", { method: "POST" }),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 200);
  const readinessQuery = statements[1];
  assert.match(readinessQuery, /telegram_upload_approvals/);
  assert.match(readinessQuery, /status = 'ready' AND m\.ingestion_status = 'imported'/);
  assert.match(readinessQuery, /json_each/);
  assert.ok(statements.some(statement => statement.includes("UPDATE upload_requests SET status = 'confirmed'")));
});

test("publishing rejects approved uploads that have not been imported and indexed", async () => {
  const statements = [];
  const env = {
    DB: {
      prepare(statement) {
        statements.push(statement);
        return {
          bind: (...values) => ({
            first: async () => statement.includes("SELECT id, catalog_item_id, entry_type")
              ? { id: values[0], catalog_item_id: "conan-series", entry_type: "episode", status: "draft" }
              : null,
            run: async () => ({ meta: { changes: 1 } })
          })
        };
      }
    }
  };
  const id = "44444444-4444-4444-8444-444444444444";
  const response = await handleCatalogRoute(
    new Request("https://api.example/v1/admin/catalog/entries/" + id + "/publish", { method: "POST" }),
    env,
    { id: "editor-1", role: "editor" }
  );
  assert.equal(response.status, 409);
  assert.deepEqual(await response.json(), { error: "ingested_media_required" });
  assert.equal(statements.some(statement => statement.includes("UPDATE catalog_entries SET status = 'published'")), false);
});
