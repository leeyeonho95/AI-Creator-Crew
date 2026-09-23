"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");

const { parseArgs, compare } = require("../verify");

test("parseArgs: 필수 옵션을 읽는다", () => {
  const o = parseArgs(["node", "verify.js", "--style", "3", "--season", "2", "--csv", "a.csv"]);
  assert.equal(o.style, 3);
  assert.equal(o.season, 2);
  assert.equal(o.csv, "a.csv");
});

test("parseArgs: 값이 빠지면 던진다", () => {
  assert.throws(() => parseArgs(["node", "verify.js", "--style"]), /값이 필요하다/);
});

test("parseArgs: 모르는 옵션은 던진다 — 오타를 조용히 넘기지 않는다", () => {
  assert.throws(() => parseArgs(["node", "verify.js", "--styel", "3"]), /모르는 옵션/);
});

const sealed = {
  datasetRoot: "0xAAAA", eloParamsHash: "0xBBBB", rankingHash: "0xCCCC",
  matchCount: 10, workCount: 4,
};
const computed = {
  datasetRoot: "0xaaaa", eloParamsHash: "0xbbbb", rankingHash: "0xcccc",
  matchCount: 10, workCount: 4,
};

test("compare: 대소문자가 달라도 같은 값으로 본다 — 체인은 소문자, 우리는 혼용", () => {
  assert.ok(compare(sealed, computed).every((r) => r.ok));
});

test("compare: 다섯 항목을 전부 대조한다", () => {
  const rows = compare(sealed, computed);
  assert.deepEqual(rows.map((r) => r.key),
    ["datasetRoot", "eloParamsHash", "matchCount", "workCount", "rankingHash"]);
});

test("★ compare: 루트만 달라도 불일치로 잡는다 — 개수만 맞는 변조를 놓치지 않는다", () => {
  const rows = compare(sealed, { ...computed, datasetRoot: "0xdead" });
  const bad = rows.filter((r) => !r.ok);
  assert.equal(bad.length, 1);
  assert.equal(bad[0].key, "datasetRoot");
  // 경기 수·작품 수는 그대로다. 그 둘만 보면 통과해버린다.
  assert.ok(rows.find((r) => r.key === "matchCount").ok);
});

/* ── 규칙 이전에 봉인된 시즌 ────────────────────────────────────
 *
 * rankingHash 계산 규칙은 2026-09-15 에 정해졌는데 styleId 255 · seasonNo 999001
 * 은 하루 먼저 봉인돼 0x00…00 이 박혔다. 되돌릴 수 없다.
 *
 * 이걸 불일치로 내면 읽는 사람한테 로그를 의심하라고 말하게 된다. 그 시즌은
 * 조작된 적이 없다. (차민지님 지적 2026-09-16)
 */

const ZERO_HASH = "0x" + "0".repeat(64);

test("★ compare: 규칙 이전에 봉인된 rankingHash(0x00…00)는 불일치가 아니라 unset 이다", () => {
  const rows = compare({ ...sealed, rankingHash: ZERO_HASH }, computed);
  const r = rows.find((x) => x.key === "rankingHash");
  assert.equal(r.status, "unset");
  assert.equal(r.ok, false);          // 대조에 성공한 것은 아니다
  // 나머지 넷은 그대로 맞는다 — 로그를 의심할 이유가 없다는 뜻이다
  assert.ok(rows.filter((x) => x.key !== "rankingHash").every((x) => x.status === "match"));
  assert.equal(rows.filter((x) => x.status === "mismatch").length, 0);
});

test("compare: 값이 실제로 다른 rankingHash 는 그대로 mismatch 다", () => {
  const rows = compare(sealed, { ...computed, rankingHash: "0xdead" });
  assert.equal(rows.find((x) => x.key === "rankingHash").status, "mismatch");
});

test("compare: 0x00…00 예외는 rankingHash 에만 준다 — 루트가 비면 그건 이상한 것이다", () => {
  const rows = compare({ ...sealed, datasetRoot: ZERO_HASH }, computed);
  assert.equal(rows.find((x) => x.key === "datasetRoot").status, "mismatch");
});

test("compare: 일치하면 status 가 match 다", () => {
  assert.ok(compare(sealed, computed).every((r) => r.status === "match"));
});
test("compare: 경기 수가 다르면 잡는다 — 봉인 후 행이 추가된 경우", () => {
  const rows = compare(sealed, { ...computed, matchCount: 11 });
  assert.equal(rows.filter((r) => !r.ok).map((r) => r.key).join(), "matchCount");
});
