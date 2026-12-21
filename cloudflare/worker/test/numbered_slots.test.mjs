import test from "node:test";
import assert from "node:assert/strict";
import { publicNumberedSlots } from "../src/numbered_slots.js";

function db(max, rows) {
  return { prepare(sql) {
    return { bind(...args) {
      return {
        first: async () => ({ n: max }),
        all: async () => ({ results: rows.filter(r => r.entry_number >= args[3] && r.entry_number < args[4]) })
      };
    } };
  } };
}
test("episode slots include empty numbers and published entries", async () => {
  const env = { DB: db(1225, [{ id: "a", entry_number: 2, title: "Episode 2" }]) };
  const res = await publicNumberedSlots(new Request("https://example.test"), env, new URL("https://example.test/?type=episodes"));
  const data = await res.json();
  assert.equal(data.total, 1225);
  assert.equal(data.items.length, 20);
  assert.deepEqual(data.items[0], { number: 1, state: "empty" });
  assert.equal(data.items[1].state, "published");
  assert.equal(data.next_start, 21);
});
test("manga includes final slot and numbers beyond the initial range", async () => {
  const res = await publicNumberedSlots(new Request("https://example.test"), { DB: db(1001, []) }, new URL("https://example.test/?type=manga&start=1000"));
  const data = await res.json();
  assert.deepEqual(data.items.map(x => x.number), [1000, 1001]);
  assert.equal(data.next_start, null);
});
test("reject invalid start and type", async () => {
  for (const query of ["type=episodes&start=-1", "type=movie"]) {
    const res = await publicNumberedSlots(new Request("https://example.test"), {}, new URL("https://example.test/?" + query));
    assert.equal(res.status, 400);
  }
});
