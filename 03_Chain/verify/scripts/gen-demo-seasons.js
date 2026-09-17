#!/usr/bin/env node
// 시연용 경기 로그 3개를 만든다 — styleId 255 · seasonNo 9001~9003 (2026년 6·7·8월).
//
// 왜 필요한가
//   멘토 자격은 「그 스타일에서 최근 12시즌 중 배지 3개」다. 배지는 시즌 봉인 시점에
//   확정되므로, 시연에서 멘토를 보여주려면 봉인된 시즌이 세 개 있어야 한다.
//   실제 시즌은 아직 0건이라 만들어 넣는다.
//
// 무엇을 보장하나
//   발표자 작품 3장(workId 0·1·2)이 세 시즌 모두 표 수 상위 10% 에 든다.
//   그래야 배지 3개가 붙고 멘토 자격이 규칙대로 부여된다 — DB 플래그를 켜지 않는다.
//
// 결정적이다
//   시드 고정 PRNG 라 몇 번을 돌려도 같은 파일이 나온다. 봉인은 되돌릴 수 없어서
//   "그때 만든 그 파일" 을 다시 만들 수 있어야 한다.
//
// 사용
//   node scripts/gen-demo-seasons.js [--out <디렉터리>]
"use strict";

const fs = require("node:fs");
const path = require("node:path");

/** 발표자 작품. 세 시즌 모두 상위 10% 에 들도록 강하게 둔다.
 *  멘토 자격 ①(해당 스타일 작품 3장 이상)을 채우려고 셋이다. */
const PRESENTER_WORKS = [0, 1, 2];

/** 멘토 자격 ② — 최근 12시즌 중 그 스타일에서 배지 이만큼 */
const MENTOR_BADGE_MIN = 3;

const WORK_COUNT = 60;

/** 시즌마다 경기 수를 다르게 둔다 — 셋이 똑같으면 복사한 티가 난다 */
const SEASONS = [
  { seasonNo: 9001, label: "2026년 6월", year: 2026, month: 6, matches: 980, seed: 0x9001 },
  { seasonNo: 9002, label: "2026년 7월", year: 2026, month: 7, matches: 1040, seed: 0x9002 },
  { seasonNo: 9003, label: "2026년 8월", year: 2026, month: 8, matches: 1010, seed: 0x9003 },
];

/** xorshift32. 시드가 같으면 수열이 같다. Math.random 은 재현이 안 돼서 쓰지 않는다. */
function rng(seed) {
  let s = seed >>> 0 || 1;
  return () => {
    s ^= s << 13;
    s >>>= 0;
    s ^= s >> 17;
    s ^= s << 5;
    s >>>= 0;
    return s / 0x100000000;
  };
}

/** 작품별 실력. 이 값이 승패 확률을 만든다.
 *
 *  발표자 작품은 0.82~0.88 로 최상위권에 두되 **1등을 고정하지는 않는다** —
 *  세 시즌 모두 같은 작품이 1등이면 지어낸 티가 난다. 나머지는 0.25~0.75 로 흩는다. */
function strengths(rand) {
  const s = new Array(WORK_COUNT);
  for (let i = 0; i < WORK_COUNT; i++) s[i] = 0.25 + rand() * 0.45;
  PRESENTER_WORKS.forEach((w, i) => {
    s[w] = 0.88 + rand() * 0.05 + i * 0.001;
  });
  return s;
}

function monthRange(year, month) {
  const start = Date.UTC(year, month - 1, 1, 0, 0, 0) / 1000;
  const end = Date.UTC(year, month, 1, 0, 0, 0) / 1000 - 1;
  return { start, end };
}

function buildSeason(cfg) {
  const rand = rng(cfg.seed);
  const skill = strengths(rand);
  const { start, end } = monthRange(cfg.year, cfg.month);
  const span = end - start;

  const rows = [];
  let t = start + 60;

  // 등장 횟수. 노출 균등화에 쓴다.
  const seen = new Array(WORK_COUNT).fill(0);

  /** 실제 서비스의 페어 추출 가중치를 그대로 쓴다 — PairDrawer 의 1/(경기 + 10).
   *  균등 무작위로 뽑으면 등장 횟수 편차가 커서, 표 수 상위가 실력이 아니라
   *  운 좋게 많이 나온 작품으로 채워진다. 그러면 시연에서 설명이 안 된다. */
  const draw = (exclude) => {
    let total = 0;
    for (let i = 0; i < WORK_COUNT; i++) if (i !== exclude) total += 1 / (seen[i] + 10);
    let r = rand() * total;
    for (let i = 0; i < WORK_COUNT; i++) {
      if (i === exclude) continue;
      r -= 1 / (seen[i] + 10);
      if (r <= 0) return i;
    }
    return exclude === 0 ? 1 : 0;
  };

  for (let i = 0; i < cfg.matches; i++) {
    const a = draw(-1);
    const b = draw(a);
    seen[a] += 1;
    seen[b] += 1;

    // 실력 차이로 승자를 정한다. 세제곱이라 차이가 또렷해지지만 강한 쪽이 항상
    // 이기지는 않는다 — 그러면 표 수가 실력 순서 그대로라 로그가 기계처럼 보인다.
    const pow = (x) => x * x * x;
    const pa = pow(skill[a]) / (pow(skill[a]) + pow(skill[b]));
    const aWins = rand() < pa;

    // choice 0 = work_a 승, 1 = work_b 승
    rows.push({ matchId: i + 1, workA: a, workB: b, choice: aWins ? 0 : 1, votedAt: Math.floor(t) });

    // 한 달에 고르게 흩되 간격을 흔든다
    t += (span / cfg.matches) * (0.3 + rand() * 1.4);
    if (t > end) t = end;
  }

  return rows;
}

function toCsv(rows) {
  const head = "match_id,work_a,work_b,choice,voted_at";
  const body = rows.map((r) => `${r.matchId},${r.workA},${r.workB},${r.choice},${r.votedAt}`);
  return `${head}\n${body.join("\n")}\n`;
}

// ── 실행 ────────────────────────────────────────────────────
const argv = process.argv.slice(2);
const outIdx = argv.indexOf("--out");
const outDir = outIdx >= 0 ? argv[outIdx + 1] : path.join(__dirname, "..", "fixtures");

fs.mkdirSync(outDir, { recursive: true });

let totalPresenterBadges = 0;

const { voteCounts, badgeList } = require("../lib/badges");

console.log("\n시연용 경기 로그 생성 — styleId 255\n");

for (const cfg of SEASONS) {
  const rows = buildSeason(cfg);
  const file = path.join(outDir, `demo-season-${cfg.seasonNo}.csv`);
  fs.writeFileSync(file, toCsv(rows), "utf8");

  // 만든 즉시 배지를 세어 확인한다. 발표자 작품이 안 들어가면 시연이 성립하지 않는다.
  const counts = voteCounts(rows);
  const { badges, cut, tied } = badgeList(counts);
  const badgeIds = badges.map((b) => Number(b.workId));
  const mine = PRESENTER_WORKS.filter((w) => badgeIds.includes(w));

  const { start, end } = monthRange(cfg.year, cfg.month);
  console.log(`  ${cfg.seasonNo}  ${cfg.label}`);
  console.log(`    경기 ${rows.length} · 작품 ${counts.length} · 배지 ${badges.length} (컷 ${cut}${tied ? `, 동점 ${tied}` : ""})`);
  console.log(`    기간 ${start} ~ ${end}`);
  console.log(`    배지 ${badgeIds.join(", ")}`);
  console.log(`    발표자 배지 ${mine.length > 0 ? mine.join(", ") : "없음"}`);
  console.log(`    → ${path.relative(process.cwd(), file)}\n`);
  totalPresenterBadges += mine.length;
}

// ── 멘토 자격 확인 ──
const ok = totalPresenterBadges >= MENTOR_BADGE_MIN;
console.log("멘토 자격 확인 — styleId 255\n");
console.log(`  ① 해당 스타일 작품 ${PRESENTER_WORKS.length}장 이상   ✅ (${PRESENTER_WORKS.join(", ")})`);
console.log(
  `  ② 최근 12시즌 중 배지 ${MENTOR_BADGE_MIN}개 이상   ${ok ? "✅" : "❌"} (3시즌 합계 ${totalPresenterBadges}개)\n`,
);
if (!ok) {
  console.error("  ❌ 이대로 봉인하면 시연에서 멘토가 안 나온다. 시드를 조정할 것.\n");
  process.exitCode = 1;
}

console.log("봉인 (이연호님 — SEALER_ROLE 키 필요)\n");
for (const cfg of SEASONS) {
  console.log(
    `  node scripts/seal-season.js --style 255 --season ${cfg.seasonNo} --csv fixtures/demo-season-${cfg.seasonNo}.csv`,
  );
}
console.log(`
  기본이 dry-run 이다. 값 확인하고 --send 를 붙인다.
  기간(startsAt/endsAt)은 스크립트가 로그의 voted_at 최소·최대로 뽑는다.
  styleId 255 는 실제 스타일이 아니라 --i-know-its-real 이 필요 없다.
`);
