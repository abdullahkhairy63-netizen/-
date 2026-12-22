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


test("viewer episode catalog includes only entries whose media completed ingestion", async () => {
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
});


test("public catalog returns a stable next cursor and applies it to the next page", async () => {
  const firstRows = Array.from({ length: 21 }, (_, index) => ({
    id: `movie-${index + 1}`,
    content_type: "movie",
    slug: `movie-${index + 1}`,
    title: `Movie ${index + 1}`,
    published_at: new Date(Date.UTC(2026, 0, 21 - index)).toISOString()
  }));
  const firstPageLast = firstRows[19];
  const expectedCursor = Buffer.from(
    firstPageLast.published_at + "~" + firstPageLast.id
  ).toString("base64url");
  let call = 0;
  let secondPageBindings;
  const env = {
    DB: {
      prepare(statement) {
        assert.match(statement, /ORDER BY published_at DESC, id DESC LIMIT \?/);
        return {
          bind: (...values) => ({
            all: async () => {
              call += 1;
              if (call === 1) {
                assert.equal(values.at(-1), 21);
                return { results: firstRows };
              }
              secondPageBindings = values;
              return { results: [{
                id: "movie-next",
                content_type: "movie",
                slug: "movie-next",
                title: "Movie next",
                published_at: "2025-12-31T00:00:00.000Z"
              }] };
            }
          })
        };
      }
    }
  };

  const firstResponse = await handleCatalogRoute(
    new Request("https://api.example/v1/catalog?type=movie"),
    env
  );
  assert.equal(firstResponse.status, 200);
  const firstResult = await firstResponse.json();
  assert.equal(firstResult.items.length, 20);
  assert.equal(firstResult.next_cursor, expectedCursor);
  assert.equal(firstResult.page_size, 20);

  const secondResponse = await handleCatalogRoute(
    new Request("https://api.example/v1/catalog?type=movie&cursor=" + expectedCursor),
    env
  );
  assert.equal(secondResponse.status, 200);
  const secondResult = await secondResponse.json();
  assert.equal(secondResult.items.length, 1);
  assert.equal(secondResult.next_cursor, null);
  assert.equal(secondPageBindings[4], firstPageLast.published_at);
  assert.equal(secondPageBindings[5], firstPageLast.published_at);
  assert.equal(secondPageBindings[6], firstPageLast.published_at);
  assert.equal(secondPageBindings[7], firstPageLast.id);
  assert.equal(secondPageBindings[8], 21);
});
