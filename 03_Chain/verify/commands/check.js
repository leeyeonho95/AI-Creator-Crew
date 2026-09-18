// check — 증명 묶음을 대조한다. **경기 로그가 필요 없다.**
//
// 읽는 것은 두 가지뿐이다. 손에 든 증명 파일과, 공개 RPC 의 봉인값.
// 우리 서버에 아무것도 묻지 않는다.
"use strict";

const fs = require("node:fs");

const { readSeason } = require("../lib/season");
const { verifyWorkProofs, tally } = require("../lib/proof");

const kst = (s) =>
  new Date((Number(s) + 9 * 3600) * 1000).toISOString().replace("T", " ").slice(0, 19);

async function run(opts) {
  let bundle;
  try {
    bundle = JSON.parse(fs.readFileSync(opts.proof, "utf8"));
  } catch (e) {
    console.error(`오류: 증명 파일을 읽지 못했다 — ${e.message}`);
    process.exit(2);
  }

  for (const k of ["styleId", "seasonNo", "workId", "entries"]) {
    if (bundle[k] === undefined) {
      console.error(`오류: 증명 파일에 ${k} 가 없다`);
      process.exit(2);
    }
  }

  // ★ 루트는 체인에서 읽는다. 묶음 안의 datasetRootForReference 는 쓰지 않는다.
  //   묶음을 만든 사람이 루트까지 지어내면 자기 증명이 자기 루트에 맞을 뿐이다.
  let sealed;
  try {
    sealed = await readSeason({
      styleId: bundle.styleId,
      seasonNo: bundle.seasonNo,
      rpcUrl: opts.rpc || bundle.rpcUrl,
      address: opts.address || bundle.registry,
    });
  } catch (e) {
    console.error(`오류: ${e.message}`);
    process.exit(2);
  }

  const v = verifyWorkProofs(bundle, sealed.datasetRoot);
  const t = tally(v.results);
  const L = "─".repeat(72);

  if (opts.json) {
    console.log(JSON.stringify({
      workId: bundle.workId, styleId: bundle.styleId, seasonNo: bundle.seasonNo,
      onchainRoot: sealed.datasetRoot, ok: v.ok,
      verified: v.verified, total: v.total, tally: t,
      results: v.results,
    }, null, 2));
    process.exit(v.ok ? 0 : 1);
  }

  console.log("");
  console.log(L);
  console.log(` 작품 ${bundle.workId} 번 — 스타일 ${sealed.styleId} · 시즌 ${sealed.seasonNo}`);
  console.log(L);
  console.log(`  체인에서 읽은 루트   ${sealed.datasetRoot}`);
  console.log(`  봉인 시각           ${kst(sealed.sealedAt)} KST`);
  console.log(`  증명된 경기         ${v.verified} / ${v.total}`);
  console.log("");

  if (opts.list) {
    console.log(`  ${"경기".padEnd(8)}${"일시".padEnd(21)}${"상대".padEnd(8)}${"결과".padEnd(6)}포함`);
    console.log(`  ${"─".repeat(52)}`);
    for (const r of v.results) {
      const bad = !r.included || !r.leafMatches;
      console.log(
        `  ${String(r.matchId).padEnd(8)}${kst(r.votedAt).padEnd(21)}${String(r.opponent).padEnd(8)}${(r.won ? "승" : "패").padEnd(6)}${bad ? "❌" : "✅"}`
      );
    }
    console.log("");
  }

  console.log(L);
  if (v.ok) {
    console.log(` ✅ ${t.played}건 전부 봉인된 기록 안에 있다.  ${t.won}승 ${t.lost}패`);
    console.log("");
    console.log("    ⚠ 이것이 증명하는 것은 포함이지 완전성이 아니다.");
    console.log("      \"이 경기들이 기록에 있다\" 는 맞지만, \"이 작품의 경기가");
    console.log("      이게 전부다\" 는 아니다 — 불리한 경기를 빼고 묶음을 만들어도");
    console.log("      남은 것들은 전부 통과한다. 그건 전체 대조로만 확인된다.");
    console.log(`      node verify.js --style ${bundle.styleId} --season ${bundle.seasonNo} --csv <전체 로그>`);
  } else {
    const bad = v.results.filter((r) => !r.included || !r.leafMatches);
    console.log(` ❌ ${bad.length}건이 봉인된 기록에 없다: ${bad.map((r) => r.matchId).join(", ")}`);
    console.log("");
    console.log("    증명 파일이 이 시즌의 것이 아니거나, 경기 내용이 변조됐다.");
  }
  console.log(L);
  console.log("");

  process.exit(v.ok ? 0 : 1);
}

module.exports = { run };
