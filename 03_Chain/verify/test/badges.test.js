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

const { parseMatchesCsv, COLUMNS } = require("../lib/csv");
const { recompute } = require("../lib/recompute");
const { rankingPreimage } = require("../lib/ranking");
const { voteCounts, countsByWork, badgeList, BADGE_TOP_RATIO } = require("../lib/badges");

const GOLDEN = path.join(__dirname, "fixtures", "golden.csv");
const HEAD = COLUMNS.join(",");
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

test("★ badgeList 는 rankingHash 의 원문 순서를 바꾸지 않는다", () => {
  const c = golden();
  const { sorted } = badgeList(c.ranked);

  /* 순서가 같은가를 본다. 참조가 같은지(assert.equal)는 보지 않는다 —
     값이 같은 새 배열을 돌려줘도 이 약속은 깨지지 않아야 한다.
     잡으려는 것은 「다시 정렬」이지 「복사」가 아니다. (이연호님 지적, 2026-09-18) */
  assert.deepEqual(
    sorted.map((r) => r.workId),
    c.ranked.map((r) => r.workId),
  );
  // 원문이 같으면 rankingHash 도 같다 — 봉인값과 대조할 수 있다는 뜻
  assert.equal(rankingPreimage(sorted), rankingPreimage(c.ranked));
});

test("인원은 ceil(랭킹 대상 수 × 10%) 이고 최소 1명이다", () => {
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


/* ★ 20회 임계값이 배지를 실제로 막는가.
 *
 * 시연 데이터는 그 달 최소 경기가 24회라 20회 미만이 0개다. 세 시즌 모두
 * 60/60 이 랭킹 대상이라 **이 규칙이 한 번도 돌지 않았다.** 「상위 10%」만 보는
 * 테스트는 임계값을 지워도 통과한다. (이연호님 지적, 2026-09-18)
 *
 * 그래서 **레이팅이 1위인데 경기가 20회 미만인 작품**을 만들어 넣는다.
 * 임계값이 없으면 그 작품이 1위 배지를 받는다. */
test("★ 20회 미만은 레이팅이 1위여도 배지를 받지 못한다", () => {
  const rows = [];
  let id = 1;
  let at = 1700000000;
  const play = (a, b, n, choice) => {
    for (let i = 0; i < n; i++) {
      rows.push(`${id},${a},${b},${typeof choice === "function" ? choice(i) : choice},${at}`);
      id += 1;
      at += 60;
    }
  };

  play(1, 2, 20, (i) => i % 2); // 1 vs 2 를 20경기 번갈아 — 둘 다 20경기
  play(2, 3, 15, 1); // 2 vs 3 을 15경기, 3 이 전승 — 3 은 레이팅 최상위지만 15경기

  const c = recompute(parseMatchesCsv([HEAD, ...rows].join("\n")));
  const counts = countsByWork(c.normalized);
  const rating = new Map(c.ratings.map((r) => [String(r.workId), BigInt(r.ratingMilli)]));

  // 전제 — 3번이 경기는 적은데 레이팅은 제일 높다
  assert.equal(counts.get("3").matches, 15);
  assert.ok(counts.get("1").matches >= 20 && counts.get("2").matches >= 20);
  assert.ok(
    rating.get("3") > rating.get("1") && rating.get("3") > rating.get("2"),
    "3번이 레이팅 1위여야 이 테스트가 의미 있다",
  );

  // 순위 대상에서 빠지고
  assert.ok(!c.ranked.some((r) => String(r.workId) === "3"), "15경기짜리가 순위 대상에 남아 있다");

  // 배지도 못 받는다
  const { badges } = badgeList(c.ranked);
  assert.ok(
    !badges.some((b) => String(b.workId) === "3"),
    "레이팅 1위지만 20회 미만인 작품이 배지를 받았다",
  );
});

/* ★ 10% 의 분모가 「참여 수」가 아니라 「랭킹 대상 수」인가.
 *
 * 문서에는 「올림(전체 × 0.1)」이라고 적혀 있었고 코드는 `ceil(ranked.length × 0.1)`
 * 이었다. 최소 경기 20 을 넣으면서 두 수가 갈라졌는데, 시연 데이터는 60/60 이라
 * 차이가 드러나지 않는다 — 위 임계값 테스트와 똑같은 자리다.
 * (이연호님 지적, 2026-09-18)
 *
 * 참여 60, 그중 20경기를 채운 것이 30 인 달을 만든다. 분모를 참여 수로 쓰면
 * 배지가 6개, 대상 수로 쓰면 3개다. */
test("★ 배지 인원의 분모는 참여 수가 아니라 랭킹 대상 수다", () => {
  const rows = [];
  let id = 1;
  let at = 1700000000;
  const play = (a, b, n) => {
    for (let i = 0; i < n; i++) {
      rows.push(`${id},${a},${b},${i % 2},${at}`);
      id += 1;
      at += 60;
    }
  };

  // 1~30 은 20경기씩 — 랭킹 대상
  for (let a = 1; a <= 29; a += 2) play(a, a + 1, 20);
  // 31~60 은 10경기씩 — 대상에서 빠진다
  for (let a = 31; a <= 59; a += 2) play(a, a + 1, 10);

  const c = recompute(parseMatchesCsv([HEAD, ...rows].join("\n")));
  const counts = countsByWork(c.normalized);

  // 전제 — 참여 60, 대상 30
  assert.equal(counts.size, 60, "참여 작품이 60 이어야 한다");
  assert.equal(c.ranked.length, 30, "랭킹 대상이 30 이어야 한다");

  const { cut, badges } = badgeList(c.ranked);
  assert.equal(cut, 3, "분모가 참여 수(60)면 6 이 나온다 — 대상 수(30)로 세야 한다");
  assert.equal(badges.length, 3);

  // 배지는 전부 대상 안에서만 나온다
  const eligible = new Set(c.ranked.map((r) => String(r.workId)));
  assert.ok(badges.every((b) => eligible.has(String(b.workId))));
});
