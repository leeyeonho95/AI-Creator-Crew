#!/usr/bin/env node
// 시연용 경기 로그 3개를 만든다 — styleId 255 · seasonNo 9001~9003 (2026년 6·7·8월).
//
// 왜 필요한가
//   멘토 자격은 「그 스타일에서 최근 12시즌 중 배지 3개」다. 배지는 시즌 봉인 시점에
//   확정되므로, 시연에서 멘토를 보여주려면 봉인된 시즌이 세 개 있어야 한다.
//   실제 시즌은 아직 0건이라 만들어 넣는다.
//
// 무엇을 보장하나
//   발표자 작품 3장(workId 0·1·2)의 **배지 합계가 멘토 자격 기준(3개) 이상**이 된다.
//   DB 플래그를 켜지 않고 규칙대로 부여되게 하려는 것이다.
//
//   ★ 매 시즌 전부 드는 것은 보장하지 않는다. 오히려 그러면 안 된다 —
//     60작품 중 발표자 3장이 매달 상위 6위의 절반을 가져가면 짜고 친 것처럼 보인다.
//     「매달 1등이 아니라 규칙대로 모아서 자격을 넘겼다」가 자격 제도가 작동한다는
//     증거다. (2026-09-17, 이연호님과 합의)
//
//   만든 뒤 배지를 실제로 세어 확인하고, 모자라면 시드를 바꿔 다시 만든다.
//   경고만 띄우지 않는다 — 우연히 되는 것과 보장되는 것은 다르다.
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

/** 발표자 작품. 셋인 것은 멘토 자격 ①(해당 스타일 작품 3장 이상) 때문이다.
 *  매 시즌 전부 들 필요는 없다 — 아래 보장 루프가 배지 **합계**만 본다. */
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

/** 달력 월의 **KST** 경계. epoch 초.
 *
 *  UTC 로 자르면 안 된다. 체인의 today() 가 `(block.timestamp + 9 hours) / 86400`
 *  이라 KST 기준이고 문서도 「달력 월」이다. UTC 로 자르면 6월 시즌이 7월 1일
 *  오전 9시까지 이어져서, 화면에 「6월인데 7월에 끝남」으로 보인다.
 *  데모 번호에는 실해가 없지만 이 로직이 실제 시즌에 쓰이면 문제가 된다.
 *  (2026-09-17 수정, 이연호님 확인) */
const KST_OFFSET = 9 * 3600;

function monthRange(year, month) {
  const start = Date.UTC(year, month - 1, 1, 0, 0, 0) / 1000 - KST_OFFSET;
  const end = Date.UTC(year, month, 1, 0, 0, 0) / 1000 - KST_OFFSET - 1;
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

const { voteCounts, badgeList } = require("../lib/badges");

/** 한 벌(세 시즌)을 만들어 본다. 파일은 아직 안 쓴다 — 조건을 못 채우면 버릴 것이라서. */
function attempt(offset) {
  const seasons = [];
  let presenterBadges = 0;

  for (const base of SEASONS) {
    const cfg = { ...base, seed: base.seed + offset };
    const rows = buildSeason(cfg);
    const counts = voteCounts(rows);
    const { badges, cut } = badgeList(counts);
    const badgeIds = badges.map((b) => Number(b.workId));
    const mine = PRESENTER_WORKS.filter((w) => badgeIds.includes(w));

    presenterBadges += mine.length;
    seasons.push({ cfg, rows, counts, badges, cut, badgeIds, mine });
  }

  return { presenterBadges, seasons };
}

/* ★ 보장 루프.
 *
 * 예전에는 만들고 나서 **경고만** 했다. 그래서 「발표자 작품이 세 시즌 모두
 * 상위 10% 에 든다」 고 주석에 적어두고도 실제로는 6개(9개가 아니라)만 붙은 채로
 * 남아 있었다. 우연히 기준을 넘고 있었을 뿐이고, 시드가 달랐으면 못 넘었다.
 *
 * 이제 조건을 채울 때까지 시드를 바꿔 다시 만든다. 찾은 offset 을 출력하므로
 * 결정성은 유지된다 — 같은 offset 이면 같은 파일이 나온다. */
const MAX_ATTEMPTS = 500;

/** ★ 통과한 시드 offset. **박아둔다.**
 *
 *  보장 루프가 badgeList(lib/badges.js)를 부른다. 그 파일이 바뀌면 — 실제로
 *  2026-09-17 에 동점 규칙이 바뀌었다 — **같은 명령이 다른 offset 을 찾아
 *  다른 CSV 를 뱉는다.** 봉인 뒤에 그러면 datasetRoot 를 다시 만들 수 없다.
 *
 *  그래서 기본 동작은 **탐색이 아니라 재현**이다. 이 값으로 만들고 조건을
 *  확인만 한다. 조건을 못 채우면 조용히 다른 offset 을 찾지 않고 **멈춘다.**
 *
 *  새 offset 이 필요할 때만 `--search` 를 주고, 찾은 값을 여기 적어 넣는다.
 *  (이연호님 지적, 2026-09-17)
 */
const SEED_OFFSET = 0;

const search = argv.includes("--search");

let offset = SEED_OFFSET;
let built = null;

if (search) {
  for (offset = 0; offset < MAX_ATTEMPTS; offset++) {
    const r = attempt(offset);
    if (r.presenterBadges >= MENTOR_BADGE_MIN) {
      built = r;
      break;
    }
  }
  if (!built) {
    console.error(`  시드를 ${MAX_ATTEMPTS} 번 바꿔도 발표자 배지가 ${MENTOR_BADGE_MIN} 개를 못 넘었다.`);
    console.error("  발표자 작품의 실력 가중(strengths)을 손봐야 한다.");
    process.exit(1);
  }
  if (offset !== SEED_OFFSET) {
    console.log(`  ★ 새 offset ${offset} 을 찾았다. SEED_OFFSET 에 적어 넣을 것.`);
  }
} else {
  built = attempt(SEED_OFFSET);
  if (built.presenterBadges < MENTOR_BADGE_MIN) {
    console.error(`  박아둔 SEED_OFFSET(${SEED_OFFSET}) 으로는 발표자 배지가 ${built.presenterBadges} 개다 — 기준 ${MENTOR_BADGE_MIN} 개 미달.`);
    console.error("  배지 규칙(lib/badges.js)이 바뀌었을 수 있다.");
    console.error("  --search 로 새 offset 을 찾고 SEED_OFFSET 에 적어 넣을 것.");
    console.error("  ⚠ 이미 봉인한 시즌이 있다면 그 CSV 는 다시 못 만든다. 봉인값부터 확인할 것.");
    process.exit(1);
  }
}

console.log("\n시연용 경기 로그 생성 — styleId 255\n");
console.log(`  시드 offset ${offset}${search ? " (탐색)" : " (박아둔 값)"}\n`);

let totalPresenterBadges = 0;

for (const { cfg, rows, counts, badges, cut, badgeIds, mine } of built.seasons) {
  const file = path.join(outDir, `demo-season-${cfg.seasonNo}.csv`);
  fs.writeFileSync(file, toCsv(rows), "utf8");

  const { start, end } = monthRange(cfg.year, cfg.month);
  console.log(`  ${cfg.seasonNo}  ${cfg.label}`);
  console.log(`    경기 ${rows.length} · 작품 ${counts.length} · 배지 ${badges.length} (컷 ${cut})`);
  console.log(`    기간 ${start} ~ ${end}  (KST 달력 월)`);
  console.log(`    배지 ${badgeIds.join(", ")}`);
  console.log(`    발표자 배지 ${mine.length > 0 ? mine.join(", ") : "없음"}`);
  console.log(`    → ${path.relative(process.cwd(), file)}\n`);
  totalPresenterBadges += mine.length;
}

// ── 멘토 자격 확인 ──
// 루프가 이미 보장했으므로 여기서 실패할 수 없다. 그래도 남겨둔다 —
// 사람이 눈으로 보고 넘어가는 지점이라서.
console.log("멘토 자격 확인 — styleId 255\n");
console.log(`  ① 해당 스타일 작품 ${PRESENTER_WORKS.length}장 이상   ✅ (${PRESENTER_WORKS.join(", ")})`);
console.log(`  ② 최근 12시즌 중 배지 ${MENTOR_BADGE_MIN}개 이상   ✅ (3시즌 합계 ${totalPresenterBadges}개)`);
console.log(`\n  매 시즌 전부 든 것은 아니다. 그래도 된다 — 보장하는 것은 합계다.\n  세 장이 매달 상위권을 독점하면 오히려 짜고 친 것처럼 보인다.\n`);

console.log("봉인 (이연호님 — SEALER_ROLE 키 필요)\n");
for (const cfg of SEASONS) {
  console.log(
    `  node scripts/seal-season.js --style 255 --season ${cfg.seasonNo} --csv fixtures/demo-season-${cfg.seasonNo}.csv`,
  );
}
console.log(`\n  기본이 dry-run 이다. 값 확인하고 --send 를 붙인다.\n  기간(startsAt/endsAt)은 스크립트가 로그의 voted_at 최소·최대로 뽑는다.\n  styleId 255 는 실제 스타일이 아니라 --i-know-its-real 이 필요 없다.\n`);
