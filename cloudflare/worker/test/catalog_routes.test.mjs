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
