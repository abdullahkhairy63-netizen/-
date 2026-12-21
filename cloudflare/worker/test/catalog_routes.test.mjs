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


test("viewer episode catalog includes only entries with a bot approval or completed ingestion", async () => {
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
  assert.match(sql, /telegram_upload_approvals/);
  assert.match(sql, /e\.entry_type = 'episode'/);
  assert.match(sql, /i\.status = 'published'/);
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
