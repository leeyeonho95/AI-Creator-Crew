"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const { buildWorkProofs, verifyWorkProofs, tally } = require("../lib/proof");
const { parseMatchesCsv } = require("../lib/csv");
const { buildFromMatches } = require("../../listener/src/merkle");

const GOLDEN_CSV = path.join(__dirname, "fixtures", "golden.csv");
const load = () => parseMatchesCsv(fs.readFileSync(GOLDEN_CSV, "utf8"));

test("작품이 치른 경기를 빠짐없이 찾는다 — workA 쪽이든 workB 쪽이든", () => {
  const matches = load();
  const b = buildWorkProofs(matches, 47);

  const expected = matches.filter((m) => m.workA === 47 || m.workB === 47).length;
  assert.equal(b.entries.length, expected);
  assert.ok(b.entries.length > 0);
  assert.equal(b.totalMatches, matches.length);
});

test("★ 증명이 전부 루트에 대해 통과한다 — 전체 로그 없이 확인된다", () => {
  const b = buildWorkProofs(load(), 47);
  const v = verifyWorkProofs(b, b.root);
  assert.ok(v.ok);
  assert.equal(v.verified, v.total);
});

test("루트가 다르면 전부 실패한다 — 다른 시즌의 증명을 들이밀 수 없다", () => {
  const b = buildWorkProofs(load(), 47);
  const v = verifyWorkProofs(b, "0x" + "ff".repeat(32));
  assert.equal(v.verified, 0);
  assert.ok(!v.ok);
});

test("★ 경기 내용을 바꾸면 걸린다 — 리프를 내용으로 다시 만들기 때문", () => {
  const b = buildWorkProofs(load(), 47);
  const tampered = JSON.parse(JSON.stringify(b));
  const lost = tampered.entries.find((e) => !e.won);
  lost.choice = lost.choice === 0 ? 1 : 0;

  const v = verifyWorkProofs(tampered, b.root);
  assert.ok(!v.ok);
  assert.equal(v.total - v.verified, 1);
  assert.equal(v.results.find((r) => !r.included || !r.leafMatches).matchId, lost.matchId);
});

test("리프만 원래 값으로 남겨둬도 걸린다 — 내용과 리프가 어긋나는 경우", () => {
  const b = buildWorkProofs(load(), 47);
  const tampered = JSON.parse(JSON.stringify(b));
  // leaf 는 건드리지 않고 votedAt 만 바꾼다. 리프를 그대로 믿으면 통과해버린다.
  tampered.entries[0].votedAt = Number(tampered.entries[0].votedAt) + 1;

  const v = verifyWorkProofs(tampered, b.root);
  assert.ok(!v.ok);
  assert.equal(v.results[0].leafMatches, false);
});

test("형제 해시를 하나 바꾸면 걸린다", () => {
  const b = buildWorkProofs(load(), 47);
  const tampered = JSON.parse(JSON.stringify(b));
  tampered.entries[0].proof[0] = "0x" + "11".repeat(32);

  const v = verifyWorkProofs(tampered, b.root);
  assert.equal(v.results[0].included, false);
});

/* ── 포함 ≠ 완전성 ────────────────────────────────────────────
 *
 * 이 테스트는 "막혀야 하는데 안 막힌다" 를 확인하는 게 아니라, **원래 못 막는다는
 * 것을 못 박아두는** 것이다. 나중에 누가 "개별 증명이 있으니 전체 대조는 필요
 * 없지 않나" 라고 할 때의 답이 여기 있다.
 */
test("★ 불리한 경기를 빼도 남은 증명은 전부 통과한다 — 포함 증명의 한계", () => {
  const b = buildWorkProofs(load(), 47);
  const before = tally(verifyWorkProofs(b, b.root).results);
  assert.ok(before.lost > 0, "진 경기가 있어야 의미 있는 시험이다");

  // 진 경기를 통째로 빼고 묶음을 다시 만든다.
  const hidden = { ...b, entries: b.entries.filter((e) => e.won) };
  const v = verifyWorkProofs(hidden, b.root);

  assert.ok(v.ok, "빠진 경기가 있어도 남은 것들은 통과한다");
  const after = tally(v.results);
  assert.equal(after.lost, 0);
  assert.equal(after.won, before.won);
  // 전적이 "전승" 으로 보인다. 이게 전체 대조(matchCount 봉인)가 따로 필요한 이유다.
});

test("승패 집계가 정규화 후 기준으로 맞다", () => {
  // workA=50 > workB=20 인 입력. 정규화되면 workA=20, workB=50, choice 뒤집힘.
  // 원래 choice=0 은 "a(50번) 승" 이므로 50번이 이긴 것으로 나와야 한다.
  const matches = [{ matchId: 1, workA: 50, workB: 20, choice: 0, votedAt: 100 }];
  const win = buildWorkProofs(matches, 50);
  const lose = buildWorkProofs(matches, 20);
  assert.equal(win.entries[0].won, true);
  assert.equal(lose.entries[0].won, false);
  assert.equal(win.entries[0].opponent, 20);
  assert.equal(lose.entries[0].opponent, 50);
});

test("경기가 없는 작품이면 빈 목록", () => {
  const b = buildWorkProofs(load(), 999999);
  assert.equal(b.entries.length, 0);
});

test("경기가 1건뿐이어도 된다 — 루트가 곧 리프다", () => {
  const matches = [{ matchId: 1, workA: 1, workB: 2, choice: 0, votedAt: 100 }];
  const b = buildWorkProofs(matches, 1);
  assert.equal(b.entries[0].proof.length, 0);
  assert.ok(verifyWorkProofs(b, b.root).ok);
});

test("★ 홀수 노드가 승격되는 트리에서도 증명이 성립한다", () => {
  // 홀수 개수는 승격(중복 아님)이라 형제 없는 레벨이 생긴다. 프루프 길이가
  // 항상 log2(n) 이 아니라는 뜻이다 — 거기서 깨지기 쉽다.
  for (const n of [3, 5, 7, 9, 11, 13]) {
    const matches = Array.from({ length: n }, (_, i) => ({
      matchId: i + 1, workA: 1, workB: i + 2, choice: i % 2, votedAt: 100 + i,
    }));
    const { root } = buildFromMatches(matches);
    const b = buildWorkProofs(matches, 1);
    assert.equal(b.entries.length, n, `n=${n}: 전부 찾아야 한다`);
    assert.ok(verifyWorkProofs(b, root).ok, `n=${n}: 전부 통과해야 한다`);
  }
});

test("tally: 검증 실패한 경기는 집계에서 뺀다", () => {
  const results = [
    { included: true, leafMatches: true, won: true },
    { included: false, leafMatches: true, won: true },
    { included: true, leafMatches: true, won: false },
  ];
  assert.deepEqual(tally(results), { played: 2, won: 1, lost: 1 });
});
