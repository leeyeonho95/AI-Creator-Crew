// prove — 작품 하나의 경기 증명 묶음을 만든다.
//
// 만드는 쪽은 전체 경기 로그가 있어야 한다(트리를 세워야 형제 해시가 나온다).
// 검증하는 쪽은 없어도 된다. 그 비대칭이 이 명령의 존재 이유다 — 창작자에게
// 48,000행 CSV 를 주는 대신 자기 경기 몇 줄과 형제 해시만 주면 된다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");

const { parseMatchesCsv } = require("../lib/csv");
const { buildWorkProofs } = require("../lib/proof");
const { DEFAULT_RPC } = require("../lib/season");

const kst = (s) =>
  new Date((Number(s) + 9 * 3600) * 1000).toISOString().replace("T", " ").slice(0, 19);

function run(opts, registry) {
  const matches = parseMatchesCsv(fs.readFileSync(opts.csv, "utf8"));
  const built = buildWorkProofs(matches, opts.work);

  if (built.entries.length === 0) {
    console.error(`오류: 작품 ${opts.work} 번의 경기가 로그에 없다`);
    process.exit(2);
  }

  const bundle = {
    // 검증하는 쪽이 "어느 시즌의 무엇인지" 를 알아야 체인에서 기준값을 읽는다.
    styleId: opts.style,
    seasonNo: opts.season,
    workId: built.workId,
    registry,
    rpcUrl: opts.rpc || DEFAULT_RPC,
    // ⚠ 참고용이다. check 는 이 값을 믿지 않고 체인에서 다시 읽는다 —
    //   묶음을 만든 사람이 루트까지 지어내면 그만이기 때문이다.
    datasetRootForReference: built.root,
    totalMatchesInSeason: built.totalMatches,
    entries: built.entries,
  };

  // 파일로 쓸 때는 공백을 넣지 않는다. 내용의 대부분이 형제 해시라 들여쓰기만으로 크게 붇는다.
  const compact = JSON.stringify(bundle);

  if (opts.out) {
    fs.writeFileSync(opts.out, compact + "\n");
  } else if (opts.json) {
    console.log(JSON.stringify(bundle, null, 2));
    return;
  }

  const bytes = Buffer.byteLength(compact);
  const csvBytes = fs.statSync(opts.csv).size;
  const L = "─".repeat(72);

  console.log("");
  console.log(L);
  console.log(` 작품 ${built.workId} 번 경기 증명`);
  console.log(L);
  console.log(`  이 작품의 경기   ${built.entries.length} 건`);
  console.log(`  시즌 전체 경기   ${built.totalMatches} 건`);
  console.log(`  형제 해시        경기당 최대 ${Math.max(...built.entries.map((e) => e.proof.length))} 개`);
  console.log("");
  console.log(`  증명 묶음        ${(bytes / 1024).toFixed(1)} KB`);
  console.log(`  전체 CSV        ${(csvBytes / 1024).toFixed(1)} KB`);
  if (bytes >= csvBytes) {
    // 숨기지 않는다. 지금 규모에서는 증명이 더 크다.
    const depth = Math.ceil(Math.log2(built.totalMatches));
    const fullSeason = 48204;                       // 기술 스펙의 시즌당 경기 수 추정
    const csvAtScale = (csvBytes * fullSeason) / built.totalMatches / 1024 / 1024;
    const proofAtScale = (bytes * Math.ceil(Math.log2(fullSeason))) / depth / 1024;
    console.log("");
    console.log("  ⚠ 지금은 증명이 더 크다. 시즌이 작아서다.");
    console.log(`    형제 해시는 경기당 log2(전체) 개다. 전체가 ${built.totalMatches} 건이면 ${depth} 개인데,`);
    console.log("    CSV 는 전체 건수에 비례해 늘어난다. 늘어나는 속도가 다르다.");
    console.log(`    시즌당 ${fullSeason.toLocaleString()} 건이면 CSV 는 약 ${csvAtScale.toFixed(1)} MB 인데`);
    console.log(`    증명은 ${proofAtScale.toFixed(0)} KB 언저리로 남는다. 이 기능이 필요해지는 건 그 규모에서다.`);
  }
  console.log("");

  const head = built.entries.slice(0, 5);
  console.log(`  ${"경기".padEnd(8)}${"일시".padEnd(21)}${"상대".padEnd(8)}결과`);
  console.log(`  ${"─".repeat(46)}`);
  for (const e of head) {
    console.log(
      `  ${String(e.matchId).padEnd(8)}${kst(e.votedAt).padEnd(21)}${String(e.opponent).padEnd(8)}${e.won ? "승" : "패"}`
    );
  }
  if (built.entries.length > head.length) {
    console.log(`  … 외 ${built.entries.length - head.length} 건`);
  }

  console.log("");
  console.log(L);
  if (opts.out) {
    console.log(` 저장: ${path.resolve(opts.out)}`);
    console.log("");
    console.log(" 이 파일만 있으면 경기 로그 없이 확인할 수 있다.");
    console.log(`   node verify.js check --proof ${opts.out}`);
  } else {
    console.log(" --out <경로> 로 저장하면 그 파일만으로 확인할 수 있다.");
  }
  console.log(L);
  console.log("");
}

module.exports = { run };
