// 배지 계산 — 표 수 상위 10%.
//
// 이 규칙의 값어치는 「봉인된 CSV 만으로 재현된다」는 것이다. 그래서 테스트도
// 골든 픽스처(실제로 체인에 봉인된 그 로그)로 확인한다.
"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const { parseMatchesCsv } = require("../lib/csv");
const { recompute } = require("../lib/recompute");
const { voteCounts, sortForBadge, badgeList, BADGE_TOP_RATIO } = require("../lib/badges");

const GOLDEN = path.join(__dirname, "fixtures", "golden.csv");
const golden = () => recompute(parseMatchesCsv(fs.readFileSync(GOLDEN, "utf8")));

test("표 수 = 그 작품이 선택된 횟수, 경기 수 = 등장한 횟수", () => {
  const m = [
    { matchId: 1, workA: 10, workB: 20, choice: 0, votedAt: 1 }, // 10 승
    { matchId: 2, workA: 10, workB: 30, choice: 1, votedAt: 2 }, // 30 승
    { matchId: 3, workA: 20, workB: 30, choice: 0, votedAt: 3 }, // 20 승
  ];
  const by = Object.fromEntries(voteCounts(m).map((r) => [r.workId, r]));

  assert.deepEqual({ ...by["10"] }, { workId: "10", votes: 1, matches: 2 });
  assert.deepEqual({ ...by["20"] }, { workId: "20", votes: 1, matches: 2 });
  assert.deepEqual({ ...by["30"] }, { workId: "30", votes: 1, matches: 2 });
});

test("표의 총합은 경기 수와 같다 — 무승부가 없으므로", () => {
  const c = golden();
  const rows = voteCounts(c.normalized);
  const totalVotes = rows.reduce((s, r) => s + r.votes, 0);
  assert.equal(totalVotes, c.matchCount);
});

test("경기 수의 총합은 경기 수의 두 배다 — 한 경기에 두 작품", () => {
  const c = golden();
  const rows = voteCounts(c.normalized);
  assert.equal(
    rows.reduce((s, r) => s + r.matches, 0),
    c.matchCount * 2,
  );
});

test("작품 수가 봉인값과 같다", () => {
  const c = golden();
  assert.equal(voteCounts(c.normalized).length, c.workCount);
});

test("정렬은 표 → 경기 → workId 순이다", () => {
  const rows = [
    { workId: "3", votes: 5, matches: 9 },
    { workId: "1", votes: 5, matches: 9 },
    { workId: "2", votes: 5, matches: 10 },
    { workId: "4", votes: 6, matches: 1 },
  ];
  assert.deepEqual(
    sortForBadge(rows).map((r) => r.workId),
    ["4", "2", "1", "3"],
  );
});

test("인원은 ceil(전체 × 10%) 이고 최소 1명이다", () => {
  const mk = (n) => Array.from({ length: n }, (_, i) => ({ workId: String(i), votes: n - i, matches: 10 }));

  assert.equal(badgeList(mk(60)).cut, 6);
  assert.equal(badgeList(mk(41)).cut, 5); // 4.1 → 5
  assert.equal(badgeList(mk(3)).cut, 1); // 0.3 → 1
  assert.equal(badgeList(mk(1)).cut, 1);
});

/* 컷에 걸친 동점은 함께 받는다. 표와 경기 수가 똑같은데 workId 가 작다는 이유로
   한쪽만 주면 설명할 수 없다 — 배지는 멘토 자격으로 이어지고 거기엔 돈이 걸린다. */
test("컷에 걸친 동점도 workId 로 가른다 — 함께 주지 않는다", () => {
  const rows = [
    { workId: "1", votes: 10, matches: 20 },
    { workId: "2", votes: 9, matches: 20 },
    { workId: "3", votes: 9, matches: 20 }, // 2번과 완전 동점
    { workId: "4", votes: 8, matches: 20 },
    ...Array.from({ length: 16 }, (_, i) => ({ workId: String(100 + i), votes: 1, matches: 20 })),
  ];
  const { cut, badges } = badgeList(rows); // 20작품 → 컷 2

  assert.equal(cut, 2);
  // 표·경기가 완전히 같아도 workId 가 가른다. 3번은 못 받는다.
  // 2026-09-17 결정 — 예전에는 컷에 걸친 동점을 함께 줬다.
  assert.equal(badges.length, 2);
  assert.deepEqual(badges.map((b) => b.workId), ["1", "2"]);
});

test("경기 수가 다르면 동점이 아니다 — 컷에서 갈린다", () => {
  const rows = [
    { workId: "1", votes: 10, matches: 20 },
    { workId: "2", votes: 9, matches: 21 },
    { workId: "3", votes: 9, matches: 20 }, // 표는 같지만 경기가 적다
    ...Array.from({ length: 17 }, (_, i) => ({ workId: String(100 + i), votes: 1, matches: 20 })),
  ];
  const { badges } = badgeList(rows);

  assert.deepEqual(badges.map((b) => b.workId), ["1", "2"]);
});

test("빈 시즌이면 배지가 없다", () => {
  const { cut, badges } = badgeList([]);
  assert.equal(cut, 0);
  assert.deepEqual(badges, []);
});

/* 봉인된 시즌(255/9999)의 로그로 실제 배지를 뽑는다. 이 값이 바뀌면 시연에서
   보여줄 결과가 달라진다는 뜻이라 고정한다. */
test("골든 픽스처의 배지 — 60작품 중 6개", () => {
  const c = golden();
  const { sorted, cut, badges } = badgeList(voteCounts(c.normalized), BADGE_TOP_RATIO);

  assert.equal(sorted.length, 60);
  assert.equal(cut, 6);
  assert.deepEqual(badges.map((b) => b.workId), ["46", "41", "38", "13", "19", "25"]);
});

/* Elo 를 안 쓴다는 것이 이 규칙의 요점이다. 표 수 1등과 레이팅 1등이 같을 필요가
   없고, 실제로 골든 픽스처에서 다르다 — 그래서 rankingHash 와 배지를 같은 값으로
   설명하면 안 된다. */
test("표 수 순서는 레이팅 순서와 다르다", () => {
  const c = golden();
  const byVotes = sortForBadge(voteCounts(c.normalized)).map((r) => r.workId);
  const byRating = [...c.ratings]
    .sort((a, b) => (BigInt(b.ratingMilli) > BigInt(a.ratingMilli) ? 1 : -1))
    .map((r) => String(r.workId));

  assert.notDeepEqual(byVotes.slice(0, 6), byRating.slice(0, 6));
});
