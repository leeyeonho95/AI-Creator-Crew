// badges — 「그 시즌 배지를 받은 작품이 이것들이다」를 체인 값으로 확인한다.
//
// 순서가 중요하다.
//
//   1. 체인에서 datasetRoot 를 읽는다
//   2. 손에 든 CSV 로 머클루트를 다시 만든다
//   3. 두 값이 다르면 **거기서 멈춘다**
//   4. 같을 때만 표를 세고 상위 10% 를 낸다
//
// 3번이 이 명령의 전부다. 로그가 봉인된 그것이 아니면 표를 세봐야 아무 의미가 없다.
// 반대로 같다면, 그 다음은 나눗셈과 정렬뿐이라 누구 컴퓨터에서 해도 답이 같다.
"use strict";

const fs = require("node:fs");

const { parseMatchesCsv } = require("../lib/csv");
const { recompute } = require("../lib/recompute");
const { readSeason } = require("../lib/season");
const { voteCounts, badgeList, BADGE_TOP_RATIO } = require("../lib/badges");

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

  // ── 1단계. 로그가 봉인된 그것인가 ──────────────────────────
  const rootOk = String(sealed.datasetRoot).toLowerCase() === String(computed.datasetRoot).toLowerCase();

  console.log(`  경기 로그 머클루트`);
  console.log(`    온체인   ${short(sealed.datasetRoot)}`);
  console.log(`    재계산   ${short(computed.datasetRoot)}   ${rootOk ? "✅" : "❌"}\n`);

  if (!rootOk) {
    console.log(`${LINE}`);
    console.log(` ❌ 로그가 봉인된 그것이 아니다. 표를 세지 않는다.`);
    console.log(`
    배지는 이 루트로 증명된다. 루트가 다르면 받은 CSV 가 봉인 당시의 로그가
    아니라는 뜻이고, 그 로그로 센 표는 아무것도 증명하지 못한다.`);
    console.log(`${LINE}\n`);
    process.exit(1);
  }

  // ── 2단계. 표를 센다 ──────────────────────────────────────
  const rows = voteCounts(computed.normalized);
  const { sorted, cut, badges, tied } = badgeList(rows, BADGE_TOP_RATIO);

  console.log(`  ✅ 봉인된 로그와 같다. 아래는 이 로그에서 직접 센 결과다.\n`);
  console.log(`  작품 ${sorted.length} · 배지 ${badges.length} (상위 ${Math.round(BADGE_TOP_RATIO * 100)}% = ${cut}${tied > 0 ? `, 동점 ${tied} 포함` : ""})\n`);

  console.log(`  순위  작품      표    경기   배지`);
  console.log(`  ──────────────────────────────────`);

  const show = Math.min(sorted.length, Math.max(badges.length + 3, 10));
  sorted.slice(0, show).forEach((r, i) => {
    const mark = i < badges.length ? "🏅" : "";
    console.log(
      `  ${String(i + 1).padStart(4)}  ${r.workId.padStart(6)}  ${String(r.votes).padStart(5)}  ${String(r.matches).padStart(5)}   ${mark}`,
    );
    if (i === badges.length - 1 && badges.length < sorted.length) {
      console.log(`  ──────────────────────────────────  컷`);
    }
  });
  if (sorted.length > show) console.log(`  … 외 ${sorted.length - show} 작품`);

  console.log(`\n${LINE}`);
  console.log(` ✅ 배지 ${badges.length} 건.  Elo 를 쓰지 않았다 — 표만 셌다.`);
  console.log(`
    이 결과는 체인의 datasetRoot 하나에 매달려 있다. 경기 한 건만 고쳐도
    루트가 달라져서 위 1단계에서 막힌다.

    ⚠ rankingHash 와는 다른 값이다. 그쪽은 「그 시즌 경기만으로 1000부터
      계산한 Elo」 순위이고 배지와 기준이 다르다 (README 참고).`);
  console.log(`${LINE}\n`);
}

module.exports = { run };
