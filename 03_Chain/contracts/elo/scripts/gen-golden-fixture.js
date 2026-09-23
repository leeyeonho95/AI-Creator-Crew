// 골든 픽스처 생성기.
//
// 목적: 고정된 입력 1000경기에 대한 최종 레이팅을 기대값으로 못박아,
//       백엔드(Java)와 검증 스크립트(JS)가 바이트 단위로 같은 결과를 내는지 CI 에서 대조한다.
//       이 테스트가 깨지면 봉인된 과거 시즌의 /verify 검증도 깨진다는 뜻이다.
//
// 결정론: 시드 고정 PRNG 를 쓴다. 외부 의존성 없이 언제 돌려도 같은 경기 목록이 나온다.
// 교차검증: 부동소수점 구현으로 따로 계산해 정수 구현과 비교한다.
//           제 정수 구현에 버그가 있으면 그게 픽스처에 박히므로 독립 확인이 필요하다.
//
// 실행: node elo/scripts/gen-golden-fixture.js
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const { computeRatings, tierOf, format, PARAMS, TABLE } = require("../lib/elo");

const SEED = 20260908;
const WORK_COUNT = 60;
const MATCH_COUNT = 1000;

// mulberry32 — 짧고 결정론적인 PRNG
function rng(seed) {
  let a = seed >>> 0;
  return function () {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const rand = rng(SEED);

// 작품마다 숨겨진 실력값을 준다. 그래야 레이팅이 실제로 퍼진다.
const skills = [];
for (let i = 0; i < WORK_COUNT; i++) skills.push(rand());

// 경기 생성. §4-3 정규화 규칙에 맞춰 workA < workB, choice 0 = A 승 으로 저장한다.
const matches = [];
let votedAt = 1788800000;
for (let i = 0; i < MATCH_COUNT; i++) {
  let a = Math.floor(rand() * WORK_COUNT);
  let b = Math.floor(rand() * WORK_COUNT);
  if (a === b) b = (b + 1) % WORK_COUNT;

  // 실제로 이긴 쪽을 실력 기반 확률로 뽑는다 (로지스틱)
  const p = 1 / (1 + Math.pow(10, (skills[b] - skills[a]) * -4));
  const aWins = rand() < p;

  const lo = Math.min(a, b);
  const hi = Math.max(a, b);
  const winner = aWins ? a : b;
  const choice = winner === lo ? 0 : 1;   // 0 = workA(작은 id) 승

  votedAt += 1 + Math.floor(rand() * 30);
  matches.push({ matchId: i + 1, workA: lo, workB: hi, choice, votedAt });
}

// ── 정수 구현 (정본) ────────────────────────────────────
const state = computeRatings(matches);

// ── 부동소수점 구현 (교차검증 전용) ─────────────────────
function floatReference(ms) {
  const r = new Map(), n = new Map();
  const init = PARAMS.initialRating / 1000;
  const ensure = (id) => { if (!r.has(id)) { r.set(id, init); n.set(id, 0); } };
  const kOf = (c) => (c <= 19 ? 32 : 16);
  for (const m of ms) {
    ensure(m.workA); ensure(m.workB);
    const w = m.choice === 0 ? m.workA : m.workB;
    const l = m.choice === 0 ? m.workB : m.workA;
    const rw = r.get(w), rl = r.get(l);
    const ew = 1 / (1 + Math.pow(10, (rl - rw) / 400));
    const el = 1 / (1 + Math.pow(10, (rw - rl) / 400));
    r.set(w, rw + kOf(n.get(w)) * (1 - ew));
    r.set(l, rl + kOf(n.get(l)) * (0 - el));
    n.set(w, n.get(w) + 1); n.set(l, n.get(l) + 1);
  }
  return r;
}
const floatR = floatReference(matches);

// ── 결과 정리 ───────────────────────────────────────────
const results = [...state.entries()]
  .map(([workId, s]) => ({
    workId,
    ratingMilli: s.rating.toString(),
    rating: format(s.rating),
    matches: s.matches,
    tier: tierOf(s.rating),
    displayed: s.matches >= PARAMS.measuringThreshold,
    ranked: s.matches >= PARAMS.rankingThreshold,
  }))
  .sort((x, y) => Number(BigInt(y.ratingMilli) - BigInt(x.ratingMilli)));

let maxDev = 0;
for (const r of results) {
  const dev = Math.abs(Number(r.ratingMilli) / 1000 - floatR.get(r.workId));
  if (dev > maxDev) maxDev = dev;
}

const tableJson = fs.readFileSync(path.join(__dirname, "..", "lib", "elo-table.json"), "utf8");
const paramsJson = fs.readFileSync(path.join(__dirname, "..", "lib", "elo-params.json"), "utf8");
const eloParamsHash = crypto.createHash("sha256").update(paramsJson).update(tableJson).digest("hex");

const fixture = {
  note: "골든 픽스처. 이 입력에 대한 expected 값이 백엔드·검증 스크립트에서 동일해야 한다.",
  seed: SEED,
  workCount: WORK_COUNT,
  matchCount: matches.length,
  eloParamsHash,
  matches,
  expected: results,
};

const outFile = path.join(__dirname, "..", "fixtures", "elo-golden.json");
fs.writeFileSync(outFile, JSON.stringify(fixture, null, 2) + "\n");

// ── 출력 ────────────────────────────────────────────────
console.log("경기 수        :", matches.length, "/ 작품 수:", WORK_COUNT);
console.log("eloParamsHash  :", eloParamsHash);
console.log("\n=== 상위 8 ===");
for (const r of results.slice(0, 8)) {
  console.log(`  #${String(r.workId).padStart(2)}  ${r.rating.padStart(9)}  ${r.tier.padEnd(9)} ${String(r.matches).padStart(3)}경기 ${r.ranked ? "" : "(랭킹 미노출)"}`);
}
console.log("\n=== 하위 4 ===");
for (const r of results.slice(-4)) {
  console.log(`  #${String(r.workId).padStart(2)}  ${r.rating.padStart(9)}  ${r.tier.padEnd(9)} ${String(r.matches).padStart(3)}경기`);
}

const dist = {};
for (const r of results) dist[r.tier] = (dist[r.tier] || 0) + 1;
console.log("\n=== 티어 분포 ===");
for (const t of ["DIAMOND", "PLATINUM", "GOLD", "SILVER", "BRONZE"]) {
  if (dist[t]) console.log(`  ${t.padEnd(9)} : ${dist[t]}개`);
}

console.log("\n=== 교차검증 (정수 vs 부동소수점) ===");
console.log("  최대 편차   :", maxDev.toFixed(4), "점  →", maxDev < 1 ? "정상 (절단 누적 범위)" : "⚠️ 확인 필요");
console.log("\n파일           :", path.relative(process.cwd(), outFile));
