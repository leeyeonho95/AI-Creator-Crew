"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const { recompute, sortForElo } = require("../lib/recompute");
const { parseMatchesCsv, COLUMNS } = require("../lib/csv");
const { eloParamsHash } = require("../lib/params");
const { rankedList, rankingPreimage, rankingHash } = require("../lib/ranking");
const golden = require("../../contracts/elo/fixtures/elo-golden.json");

const HEAD = COLUMNS.join(",");
const GOLDEN_CSV = path.join(__dirname, "fixtures", "golden.csv");

/* ── 크로스체크 ─────────────────────────────────────────────
 *
 * 검증 CLI 가 쓰는 계산이 contracts/elo 의 골든 픽스처와 바이트 단위로 같아야 한다.
 * 다르면 검증 화면이 멀쩡한 시즌을 두고 "불일치" 를 띄운다 — 코드는 정상인데 화면이
 * 거짓말을 하는 상태다. 프론트 merkle.crosscheck.test.ts 와 같은 취지다.
 *
 * ⚠ 이 테스트가 깨졌을 때 기대값을 새 결과로 덮어쓰면 안 된다. 계산 규칙이 바뀌면
 *   이미 온체인에 봉인된 과거 시즌의 검증이 영구히 깨진다.
 */

test("eloParamsHash 가 골든 픽스처와 같다", () => {
  assert.equal(eloParamsHash(), golden.eloParamsHash);
});

test("★ 레이팅이 골든 픽스처와 전부 일치한다 — 정렬 기준이 맞다는 증거", () => {
  const r = recompute(parseMatchesCsv(fs.readFileSync(GOLDEN_CSV, "utf8")));
  const mine = new Map(r.ratings.map((x) => [x.workId, x]));

  const expected = Object.values(golden.expected);
  assert.equal(expected.length, 60);

  for (const e of expected) {
    const m = mine.get(e.workId);
    assert.ok(m, `workId ${e.workId} 가 결과에 없다`);
    assert.equal(m.ratingMilli, String(e.ratingMilli), `workId ${e.workId} 레이팅`);
    assert.equal(m.matches, e.matches, `workId ${e.workId} 경기 수`);
    assert.equal(m.tier, e.tier, `workId ${e.workId} 티어`);
  }
});

test("경기 수·작품 수가 골든 픽스처와 같다", () => {
  const r = recompute(parseMatchesCsv(fs.readFileSync(GOLDEN_CSV, "utf8")));
  assert.equal(r.matchCount, golden.matchCount);
  assert.equal(r.workCount, golden.workCount);
});

test("같은 입력이면 항상 같은 루트·해시 — 재계산이 결정적이다", () => {
  const text = fs.readFileSync(GOLDEN_CSV, "utf8");
  const a = recompute(parseMatchesCsv(text));
  const b = recompute(parseMatchesCsv(text));
  assert.equal(a.datasetRoot, b.datasetRoot);
  assert.equal(a.rankingHash, b.rankingHash);
});

test("CSV 행 순서가 뒤섞여도 결과가 같다 — 정렬을 우리가 한다", () => {
  const lines = fs.readFileSync(GOLDEN_CSV, "utf8").trim().split("\n");
  const head = lines[0];
  const body = lines.slice(1);
  const shuffled = [...body].reverse();

  const a = recompute(parseMatchesCsv([head, ...body].join("\n")));
  const b = recompute(parseMatchesCsv([head, ...shuffled].join("\n")));
  assert.equal(a.datasetRoot, b.datasetRoot);
  assert.equal(a.rankingHash, b.rankingHash);
});

test("★ 경기 한 건만 바꿔도 머클루트가 달라진다 — 변조가 드러난다", () => {
  const lines = fs.readFileSync(GOLDEN_CSV, "utf8").trim().split("\n");
  const base = recompute(parseMatchesCsv(lines.join("\n")));

  // 승자만 뒤집는다. 경기 수·작품 수는 그대로라 그 둘로는 못 잡는다.
  const cells = lines[1].split(",");
  cells[3] = cells[3] === "0" ? "1" : "0";
  const tampered = recompute(parseMatchesCsv([lines[0], cells.join(","), ...lines.slice(2)].join("\n")));

  assert.equal(tampered.matchCount, base.matchCount);
  assert.equal(tampered.workCount, base.workCount);
  assert.notEqual(tampered.datasetRoot, base.datasetRoot, "루트가 같으면 변조를 못 잡는다");
});

test("★ 정렬 기준이 둘이다 — Elo 는 voted_at, 머클은 match_id", () => {
  // match_id 순서와 voted_at 순서가 어긋나는 입력을 만든다.
  const m = [
    { matchId: 1, workA: 10, workB: 20, choice: 0, votedAt: 300 },
    { matchId: 2, workA: 10, workB: 30, choice: 0, votedAt: 100 },
    { matchId: 3, workA: 10, workB: 40, choice: 0, votedAt: 200 },
  ];
  assert.deepEqual(sortForElo(m).map((x) => x.matchId), [2, 3, 1]);
});

test("voted_at 이 같으면 match_id 로 가른다 — 순서가 흔들리면 레이팅이 달라진다", () => {
  const m = [
    { matchId: 9, workA: 1, workB: 2, choice: 0, votedAt: 100 },
    { matchId: 4, workA: 1, workB: 3, choice: 0, votedAt: 100 },
  ];
  assert.deepEqual(sortForElo(m).map((x) => x.matchId), [4, 9]);
});

test("정규화된 choice 로 Elo 를 돌린다 — 안 그러면 승자가 반대가 된다", () => {
  // work_a > work_b 로 뒤집힌 입력. merkle.js 가 재배치하며 choice 도 뒤집는다.
  //   원본: workA=50, workB=20, choice=0 (=a 승, 50번 승)
  //   정규화: workA=20, workB=50, choice=1 (=b 승, 여전히 50번 승)
  const flipped = recompute([{ matchId: 1, workA: 50, workB: 20, choice: 0, votedAt: 1 }]);
  const already = recompute([{ matchId: 1, workA: 20, workB: 50, choice: 1, votedAt: 1 }]);

  assert.equal(flipped.datasetRoot, already.datasetRoot, "정규화는 멱등이어야 한다");

  const winner = flipped.ratings.find((r) => r.workId === 50);
  const loser = flipped.ratings.find((r) => r.workId === 20);
  assert.ok(BigInt(winner.ratingMilli) > BigInt(loser.ratingMilli), "50번이 이겼어야 한다");
});

/* ── 순위 해시 규칙 (2026-09-15 신규 정의) ────────────────── */

test("순위 해시: 랭킹 임계값 미만 작품은 빼고 센다", () => {
  const ratings = [
    { workId: 1, ratingMilli: "1200000", matches: 25 },
    { workId: 2, ratingMilli: "1100000", matches: 5 },
  ];
  const ranked = rankedList(ratings, 20);
  assert.deepEqual(ranked.map((r) => r.workId), [1]);
});

test("순위 해시: 레이팅 내림차순, 동점이면 workId 오름차순", () => {
  const ratings = [
    { workId: 7, ratingMilli: "1000000", matches: 30 },
    { workId: 3, ratingMilli: "1200000", matches: 30 },
    { workId: 5, ratingMilli: "1000000", matches: 30 },
  ];
  const ranked = rankedList(ratings, 20);
  assert.deepEqual(ranked.map((r) => r.workId), [3, 5, 7]);
  assert.equal(rankingPreimage(ranked), "3:1200000\n5:1000000\n7:1000000");
});

test("순위 해시: 입력 순서가 달라도 같은 해시", () => {
  const a = [
    { workId: 1, ratingMilli: "1200000", matches: 30 },
    { workId: 2, ratingMilli: "1100000", matches: 30 },
  ];
  const b = [...a].reverse();
  assert.equal(rankingHash(rankedList(a, 20)), rankingHash(rankedList(b, 20)));
});

test("순위 해시: 레이팅이 1/1000 만 달라도 해시가 바뀐다", () => {
  const a = [{ workId: 1, ratingMilli: "1200000", matches: 30 }];
  const b = [{ workId: 1, ratingMilli: "1200001", matches: 30 }];
  assert.notEqual(rankingHash(rankedList(a, 20)), rankingHash(rankedList(b, 20)));
});

test("순위 해시: 랭킹 대상이 없으면 빈 문자열의 해시", () => {
  const ranked = rankedList([{ workId: 1, ratingMilli: "1000000", matches: 3 }], 20);
  assert.equal(ranked.length, 0);
  assert.equal(rankingPreimage(ranked), "");
});

/* ── 시즌 순위 임계값 ─────────────────────────────────────────
 *
 * `recompute()` 가 **어떤 임계값을 쓰는지** 고정한다.
 *
 * 골든 픽스처로는 이걸 못 잡는다. 1,000경기를 60작품이 나눠 가져서 전원이
 * 20경기 이상이고(최소값이 정확히 20), 그래서 임계값이 10이든 20이든 순위
 * 대상이 60개로 똑같다. 실제로 recompute.js 의 임계값을 바꿔도 이 파일의
 * 나머지 테스트가 전부 통과한다 — 변경이 조용히 되돌아가도 아무도 못 잡는다.
 * (이연호님 지적, 2026-09-17)
 *
 * 이 값은 온체인 rankingHash 를 정한다. 조용히 바뀌면 봉인값이 달라지는데
 * 봉인은 되돌릴 수 없다. 그래서 10~19 구간 작품을 일부러 섞어 고정한다.
 *
 * ⚠ 기대값에 PARAMS 를 쓰지 않는다. 상수를 참조하면 상수가 바뀔 때 양쪽이
 *   같이 움직여서 테스트가 통과해 버린다 — 잡으려는 것이 바로 그 경우다.
 */

/** work_a < work_b 로만 만든다 — 정규화가 끼어들 여지를 없앤다 */
function pairCsv(pairs) {
  const rows = [];
  let id = 1;
  let at = 1700000000;
  for (const [a, b, n] of pairs) {
    for (let i = 0; i < n; i++) {
      rows.push(`${id},${a},${b},${i % 2},${at}`);
      id += 1;
      at += 60;
    }
  }
  return [HEAD, ...rows].join("\n");
}

/** 1↔2 를 20경기, 2↔3 을 15경기 → 작품별 경기 수 1:20, 2:35, 3:15 */
const THRESHOLD_CSV = pairCsv([
  [1, 2, 20],
  [2, 3, 15],
]);

test("★ recompute 는 랭킹 등재 기준(20경기)으로 시즌 순위를 낸다", () => {
  const r = recompute(parseMatchesCsv(THRESHOLD_CSV));

  const played = new Map(r.ratings.map((x) => [x.workId, x.matches]));
  assert.equal(played.get(1), 20, "작품 1 은 20경기여야 한다");
  assert.equal(played.get(2), 35, "작품 2 는 35경기여야 한다");
  assert.equal(played.get(3), 15, "작품 3 은 15경기여야 한다");

  // 15경기짜리는 순위에서 빠진다. 20 이 아닌 값을 쓰면 여기서 깨진다.
  assert.deepEqual(
    r.ranked.map((x) => x.workId).sort((a, b) => a - b),
    [1, 2],
  );
});

test("임계값이 순위를 실제로 가른다 — 위 테스트가 헛돌지 않는다는 증거", () => {
  const r = recompute(parseMatchesCsv(THRESHOLD_CSV));

  assert.equal(rankedList(r.ratings, 20).length, 2);
  assert.equal(rankedList(r.ratings, 10).length, 3);

  // 대상이 다르면 봉인되는 해시도 다르다 — 이 변경이 왜 위험한지의 근거
  assert.notEqual(
    rankingHash(rankedList(r.ratings, 20)),
    rankingHash(rankedList(r.ratings, 10)),
  );
});
