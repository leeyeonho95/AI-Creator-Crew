// badges — 「그 시즌 배지를 받은 작품이 이것들이다」를 체인 값으로 확인한다.
//
// 순서가 중요하다.
//
//   1. 체인에서 datasetRoot 와 rankingHash 를 읽는다
//   2. 손에 든 CSV 로 둘 다 다시 만든다
//   3. 하나라도 다르면 **거기서 멈춘다**
//   4. 같을 때만 상위 10% 를 낸다
//
// 3번이 이 명령의 전부다. 로그가 봉인된 그것이 아니거나 계산 규칙이 달라졌으면
// 순위를 내봐야 아무 의미가 없다. 반대로 둘 다 같다면, 그 다음은 배열을 앞에서
// 자르는 일뿐이라 누구 컴퓨터에서 해도 답이 같다.
//
// **rankingHash 가 배지의 직접 근거다.** 배지는 그 해시가 봉인한 순위의 앞쪽
// 10% 이므로, 해시가 맞으면 배지도 맞다. datasetRoot 도 같이 보는 것은 "이 CSV 가
// 봉인된 그 로그냐" 를 따로 못 박기 위해서다 — 순위만 맞고 로그가 다를 수는 없지만,
// 어디가 어긋났는지 짚어주려면 항목이 나뉘어 있는 편이 낫다.
"use strict";

const fs = require("node:fs");

const { parseMatchesCsv } = require("../lib/csv");
const { recompute } = require("../lib/recompute");
const { readSeason } = require("../lib/season");
const { countsByWork, badgeList, BADGE_TOP_RATIO } = require("../lib/badges");

const LINE = "────────────────────────────────────────────────────────────────────────";
const kst = (s) =>
  new Date((Number(s) + 9 * 3600) * 1000).toISOString().replace("T", " ").slice(0, 19);
const short = (h) => (typeof h === "string" && h.length > 22 ? `${h.slice(0, 12)}…${h.slice(-8)}` : h);

async function run(opts, address) {
  let csv;
  try {
    csv = fs.readFileSync(opts.csv, "utf8");
  } catch (e) {
    console.error(`오류: 경기 로그를 읽지 못했다 — ${e.message}`);
    process.exit(2);
  }

  let matches;
  try {
    matches = parseMatchesCsv(csv);
  } catch (e) {
    console.error(`오류: ${e.message}`);
    process.exit(2);
  }

  const computed = recompute(matches);

  let sealed;
  try {
    sealed = await readSeason({
      styleId: opts.style,
      seasonNo: opts.season,
      rpcUrl: opts.rpc,
      address,
    });
  } catch (e) {
    // readSeason 은 미봉인이면 notSealed 를 달아 던진다. 오류가 아니라 상태다.
    if (e.notSealed) {
      console.log(`\n${LINE}`);
      console.log(` 스타일 ${opts.style} · 시즌 ${opts.season} 은 아직 봉인되지 않았다.`);
      console.log(`
    배지는 봉인 시점에 확정된다. 진행 중 시즌에는 배지가 없다 — 월말에
    순위가 밀릴 수 있어서 확정된 것만 배지다.`);
      console.log(`${LINE}\n`);
      process.exit(1);
    }
    console.error(`오류: 체인에서 시즌을 읽지 못했다 — ${e.message}`);
    process.exit(2);
  }

  console.log(`\n${LINE}`);
  console.log(` 시즌 배지 — 스타일 ${opts.style} · 시즌 ${opts.season}`);
  console.log(LINE);

  console.log(`  봉인 시각    ${kst(sealed.sealedAt)} KST`);
  console.log(`  경기 로그    ${opts.csv}\n`);

  // ── 1단계. 로그와 순위가 봉인된 그것인가 ────────────────────
  const rootOk = String(sealed.datasetRoot).toLowerCase() === String(computed.datasetRoot).toLowerCase();
  const rankOk = String(sealed.rankingHash).toLowerCase() === String(computed.rankingHash).toLowerCase();
  // ★ 규칙이 정해지기 전에 봉인돼 값이 아예 없는 경우. 값이 다른 것과 다르다 —
  //   배지를 못 내는 것은 같지만, 그 시즌은 조작된 적이 없다. (차민지님 지적 2026-09-16)
  const rankUnset = !rankOk && /^0x0+$/i.test(String(sealed.rankingHash));

  console.log(`  경기 로그 머클루트`);
  console.log(`    온체인   ${short(sealed.datasetRoot)}`);
  console.log(`    재계산   ${short(computed.datasetRoot)}   ${rootOk ? "✅" : "❌"}\n`);

  console.log(`  시즌 순위 해시   ← 배지의 직접 근거`);
  console.log(`    온체인   ${short(sealed.rankingHash)}`);
  console.log(`    재계산   ${short(computed.rankingHash)}   ${rankOk ? "✅" : rankUnset ? "—" : "❌"}\n`);

  if (rootOk && rankUnset) {
    console.log(`${LINE}`);
    console.log(` ⚠ 순위가 봉인되지 않은 시즌이다. 배지를 내지 않는다.`);
    console.log(`
    불일치가 아니다. 온체인 rankingHash 가 0x00…00 이라 맞춰볼 대상이 없다.
    규칙이 정해지기 전에 봉인됐고 되돌릴 수 없다. 경기 로그는 맞았다.

    배지는 봉인된 순위의 앞쪽 10% 다. 봉인된 순위가 없으면 낼 근거가 없다 —
    지금 계산한 순위로 내면 그건 체인이 아니라 우리가 정한 것이 된다.`);
    console.log(`${LINE}\n`);
    process.exit(3);
  }

  if (!rootOk || !rankOk) {
    console.log(`${LINE}`);
    console.log(` ❌ 봉인된 값과 다르다. 배지를 내지 않는다.`);
    console.log(`
    ${!rootOk ? "경기 로그가 봉인 당시의 그것이 아니다." : "경기 로그는 맞는데 순위가 다르다 — 계산 규칙이 바뀌었을 수 있다."}
    배지는 이 값들로 증명된다. 어긋난 채로 센 순위는 아무것도 증명하지 못한다.`);
    console.log(`${LINE}\n`);
    process.exit(1);
  }

  // ── 2단계. 상위 10% 를 자른다 ───────────────────────────────
  //
  // 여기서 다시 정렬하지 않는다. computed.ranked 가 rankingHash 의 원문이고,
  // 위에서 그 해시가 봉인값과 같다는 것을 이미 확인했다.
  const { sorted, cut, badges } = badgeList(computed.ranked, BADGE_TOP_RATIO);
  const counts = countsByWork(computed.normalized);

  console.log(`  ✅ 봉인된 값과 같다. 아래는 그 순위의 앞쪽이다.\n`);
  // 참여 수와 대상 수를 나눠 적는다. 배지 인원의 분모는 **대상 수** 인데 시연
  // 데이터는 둘이 같아서(60/60) 한 숫자만 보여주면 구분이 안 된다.
  console.log(
    `  참여 ${counts.size} · 랭킹 대상 ${sorted.length} · 배지 ${badges.length}` +
      ` (대상의 ${Math.round(BADGE_TOP_RATIO * 100)}% → 올림 = ${cut})`,
  );
  console.log(`  순위 대상은 그 시즌 ${20}경기 이상이다 (rankingThreshold).\n`);

  console.log(`  순위  작품    레이팅   표    경기   배지`);
  console.log(`  ─────────────────────────────────────────`);

  const show = Math.min(sorted.length, Math.max(badges.length + 3, 10));
  sorted.slice(0, show).forEach((r, i) => {
    const mark = i < badges.length ? "🏅" : "";
    const c = counts.get(String(r.workId)) ?? { votes: 0, matches: 0 };
    console.log(
      `  ${String(i + 1).padStart(4)}  ${String(r.workId).padStart(5)}  ${String(r.rating).padStart(8)}  ${String(c.votes).padStart(4)}  ${String(c.matches).padStart(5)}   ${mark}`,
    );
    if (i === badges.length - 1 && badges.length < sorted.length) {
      console.log(`  ─────────────────────────────────────────  컷`);
    }
  });
  if (sorted.length > show) console.log(`  … 외 ${sorted.length - show} 작품`);

  console.log(`\n${LINE}`);
  console.log(` ✅ 배지 ${badges.length} 건.`);
  console.log(`
    순위는 그 시즌 경기만으로 1000 부터 다시 계산한 Elo 다. 누적 레이팅이 아니다.
    표·경기 수는 보조 지표로만 보여준다 — 순위에는 쓰지 않는다.

    이 결과는 체인의 rankingHash 하나에 매달려 있다. 경기 한 건만 고쳐도
    루트와 순위가 함께 달라져서 위 1단계에서 막힌다.`);
  console.log(`${LINE}\n`);
}

module.exports = { run };
