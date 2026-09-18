// 배지 계산 — 그 시즌 Elo 순위 상위 10%.
//
// 이 규칙의 값어치는 「봉인된 rankingHash 하나로 증명된다」는 것이다. 배지가 그
// 해시가 봉인한 순위의 앞쪽 10% 이므로, 해시가 맞으면 배지도 맞다.
//
// 그래서 테스트의 핵심은 **badgeList 가 rankingHash 의 원문을 그대로 쓰는지**다.
// 다시 정렬하거나 다른 목록을 만들면 그 연결이 끊어진다.
"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const { parseMatchesCsv } = require("../lib/csv");
const { recompute } = require("../lib/recompute");
const { rankingPreimage } = require("../lib/ranking");
const { voteCounts, countsByWork, badgeList, BADGE_TOP_RATIO } = require("../lib/badges");

const GOLDEN = path.join(__dirname, "fixtures", "golden.csv");
const golden = () => recompute(parseMatchesCsv(fs.readFileSync(GOLDEN, "utf8")));

/* ── 보조 지표 (순위에는 안 쓴다) ────────────────────────── */

test("표 수 = 그 작품이 선택된 횟수, 경기 수 = 등장한 횟수", () => {
  const m = [
    { workA: 1n, workB: 2n, choice: 0 },
    { workA: 1n, workB: 3n, choice: 1 },
    { workA: 2n, workB: 3n, choice: 0 },
  ];
  const by = countsByWork(m);
  assert.deepEqual(by.get("1"), { workId: "1", votes: 1, matches: 2 });
  assert.deepEqual(by.get("2"), { workId: "2", votes: 1, matches: 2 });
  assert.deepEqual(by.get("3"), { workId: "3", votes: 1, matches: 2 });
});

test("표의 총합은 경기 수와 같다 — 무승부가 없으므로", () => {
  const c = golden();
  const total = voteCounts(c.normalized).reduce((s, r) => s + r.votes, 0);
  assert.equal(total, c.matchCount);
});

/* ── 배지 ────────────────────────────────────────────────── */

test("★ badgeList 는 rankingHash 의 원문을 그대로 쓴다", () => {
  const c = golden();
  const { sorted } = badgeList(c.ranked);

  // 같은 배열이어야 한다. 다시 정렬하면 봉인된 순서와 어긋날 여지가 생긴다.
  assert.equal(sorted, c.ranked);
  assert.equal(rankingPreimage(sorted), rankingPreimage(c.ranked));
});

test("인원은 ceil(전체 × 10%) 이고 최소 1명이다", () => {
  const rows = (n) => Array.from({ length: n }, (_, i) => ({ workId: i + 1, ratingMilli: String(2000000 - i) }));

  assert.equal(badgeList(rows(60)).cut, 6);
  assert.equal(badgeList(rows(61)).cut, 7); // 6.1 -> 올림
  assert.equal(badgeList(rows(1)).cut, 1);
  assert.equal(badgeList(rows(5)).cut, 1); // 0.5 -> 올림해도 1
});

test("빈 시즌이면 배지가 없다", () => {
  const { cut, badges } = badgeList([]);
  assert.equal(cut, 0);
  assert.deepEqual(badges, []);
});

test("레이팅이 같아도 컷 아래는 받지 못한다 — workId 가 가른다", () => {
  // rankedList 가 레이팅 내림차순 → workId 오름차순으로 이미 정렬해 준다.
  const ranked = [
    { workId: 1, ratingMilli: "1200000" },
    { workId: 2, ratingMilli: "1100000" },
    { workId: 3, ratingMilli: "1100000" }, // 2번과 레이팅 동점
    ...Array.from({ length: 17 }, (_, i) => ({ workId: 100 + i, ratingMilli: "1000000" })),
  ];
  const { cut, badges } = badgeList(ranked); // 20작품 -> 컷 2

  assert.equal(cut, 2);
  assert.deepEqual(badges.map((b) => b.workId), [1, 2]);
});

/* 봉인된 시즌(255/9999)의 로그로 실제 배지를 뽑는다. 이 값이 바뀌면 시연에서
   보여줄 결과가 달라진다는 뜻이라 고정한다. */
test("골든 픽스처의 배지 — 60작품 중 6개", () => {
  const c = golden();
  const { sorted, cut, badges } = badgeList(c.ranked, BADGE_TOP_RATIO);

  assert.equal(sorted.length, 60);
  assert.equal(cut, 6);
  assert.equal(badges.length, 6);

  // 레이팅 내림차순이어야 한다
  for (let i = 1; i < badges.length; i++) {
    assert.ok(
      BigInt(badges[i - 1].ratingMilli) >= BigInt(badges[i].ratingMilli),
      `${i - 1}번째가 ${i}번째보다 레이팅이 낮다`,
    );
  }
});

/* ★ 이 규칙의 요점. 배지가 rankingHash 가 봉인한 순위의 앞쪽이라는 것. */
test("★ 배지는 봉인된 순위의 앞에서 잘라낸 것이다", () => {
  const c = golden();
  const { badges, cut } = badgeList(c.ranked);

  assert.deepEqual(
    badges.map((b) => b.workId),
    c.ranked.slice(0, cut).map((r) => r.workId),
  );
});

/* 순위 대상은 그 시즌 20경기 이상이다. rankingHash 가 그 기준으로 봉인돼 있어서
   다른 값을 쓰면 대조가 깨진다. */
test("순위 대상은 그 시즌 20경기 이상이다", () => {
  const c = golden();
  const counts = countsByWork(c.normalized);

  for (const r of c.ranked) {
    assert.ok(
      counts.get(String(r.workId)).matches >= 20,
      `작품 ${r.workId} 가 20경기 미만인데 순위에 있다`,
    );
  }
});
