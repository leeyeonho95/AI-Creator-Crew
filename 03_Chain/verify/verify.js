#!/usr/bin/env node
// 봉인된 시즌 검증 CLI (Jira S15P21A302-162).
//
//   node verify.js --style 3 --season 1 --csv ./season_3_202609.csv
//
// 하는 일은 하나다. **체인에서 읽은 봉인값과, CSV 로 다시 계산한 값을 대조한다.**
// 우리 서버에 아무것도 묻지 않는다 — RPC 는 공개이고 CSV 는 손에 들고 있는 파일이다.
// 그래서 우리를 믿지 않는 사람도 같은 명령으로 같은 결과를 얻는다.
//
// 화면(SC-28)보다 CLI 를 먼저 만드는 이유는, 계산이 맞는지를 화면 코드와 분리해서
// 확인할 수 있어서다. 여기서 맞으면 화면은 같은 계산을 붙이는 일만 남는다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");

const { readSeason, DEFAULT_RPC } = require("./lib/season");
const { parseMatchesCsv } = require("./lib/csv");
const { recompute } = require("./lib/recompute");

const DEPLOYMENTS = path.join(__dirname, "..", "contracts", "deployments", "ssafy.json");

function parseArgs(argv) {
  const out = { rpc: DEFAULT_RPC };
  for (let i = 2; i < argv.length; i++) {
    const a = argv[i];
    const next = () => {
      const v = argv[++i];
      if (v === undefined) throw new Error(`${a} 에 값이 필요하다`);
      return v;
    };
    switch (a) {
      case "--style": out.style = Number(next()); break;
      case "--season": out.season = Number(next()); break;
      case "--csv": out.csv = next(); break;
      case "--rpc": out.rpc = next(); break;
      case "--address": out.address = next(); break;
      case "--json": out.json = true; break;
      case "--dry-run": out.dryRun = true; break;
      case "--show-ranking": out.showRanking = true; break;
      case "-h": case "--help": out.help = true; break;
      default: throw new Error(`모르는 옵션: ${a}`);
    }
  }
  return out;
}

const USAGE = `
봉인된 시즌 검증 — 체인의 봉인값과 경기 로그 재계산 결과를 대조한다

  node verify.js --style <n> --season <n> --csv <경로> [옵션]

필수
  --csv <경로>      경기 로그 CSV (match_id,work_a,work_b,choice,voted_at)
  --style <n>       스타일 id        (--dry-run 이면 필요 없다)
  --season <n>      시즌 번호         (--dry-run 이면 필요 없다)
                    캘린더가 아니라 스타일별 순번이다

옵션
  --address <0x..>  SeasonRegistry 주소. 생략하면 deployments/ssafy.json 을 쓴다
  --rpc <url>       기본값 ${DEFAULT_RPC}
  --dry-run         체인을 읽지 않고 CSV 로 계산한 값만 출력한다.
                    봉인 전에 "무엇을 봉인할지" 확인하는 용도다 — 이 값들이
                    그대로 sealSeason 의 인자가 된다
  --show-ranking    순위 해시의 원문을 함께 출력한다 (불일치 원인 추적용)
  --json            사람이 읽는 표 대신 JSON 으로 출력한다

종료 코드
  0  전부 일치      1  불일치      2  실행 오류(파일 없음·미봉인 등)
`;

function registryAddress(explicit) {
  if (explicit) return explicit;
  if (!fs.existsSync(DEPLOYMENTS)) {
    throw new Error(`${DEPLOYMENTS} 가 없다. --address 로 직접 넘길 것`);
  }
  const addr = JSON.parse(fs.readFileSync(DEPLOYMENTS, "utf8")).contracts?.SeasonRegistry;
  if (!addr) throw new Error("ssafy.json 에 SeasonRegistry 주소가 없다");
  return addr;
}

const kst = (sec) =>
  new Date((sec + 9 * 3600) * 1000).toISOString().replace("T", " ").slice(0, 19) + " KST";

function compare(sealed, computed) {
  return [
    { key: "datasetRoot", label: "경기 로그 머클루트", onchain: sealed.datasetRoot, local: computed.datasetRoot },
    { key: "eloParamsHash", label: "Elo 파라미터 해시", onchain: sealed.eloParamsHash, local: computed.eloParamsHash },
    { key: "matchCount", label: "경기 수", onchain: String(sealed.matchCount), local: String(computed.matchCount) },
    { key: "workCount", label: "작품 수", onchain: String(sealed.workCount), local: String(computed.workCount) },
    { key: "rankingHash", label: "최종 순위 해시", onchain: sealed.rankingHash, local: computed.rankingHash },
  ].map((r) => ({ ...r, ok: r.onchain.toLowerCase() === r.local.toLowerCase() }));
}

const short = (v) => (v.startsWith("0x") && v.length > 20 ? `${v.slice(0, 10)}…${v.slice(-8)}` : v);

function render(sealed, computed, rows, opts) {
  const L = "─".repeat(72);
  console.log(`\n${L}`);
  console.log(` 시즌 검증 — 스타일 ${sealed.styleId} · 시즌 ${sealed.seasonNo}`);
  console.log(L);
  console.log(`  기간        ${kst(sealed.startsAt)}  →  ${kst(sealed.endsAt)}`);
  console.log(`  봉인 시각    ${kst(sealed.sealedAt)}`);
  console.log(`  경기 로그    ${path.resolve(opts.csv)}`);

  console.log(`\n  ${"항목".padEnd(22)}${"온체인 봉인값".padEnd(24)}${"재계산 결과".padEnd(24)}`);
  console.log(`  ${"─".repeat(68)}`);
  for (const r of rows) {
    console.log(
      `  ${r.label.padEnd(20)}  ${short(r.onchain).padEnd(22)}  ${short(r.local).padEnd(22)}  ${r.ok ? "✅" : "❌"}`
    );
  }

  const bad = rows.filter((r) => !r.ok);
  console.log(`\n${L}`);
  if (bad.length === 0) {
    console.log(" ✅ 전부 일치. 봉인 이후 경기 로그가 바뀌지 않았다.");
  } else {
    console.log(` ❌ ${bad.length}건 불일치: ${bad.map((r) => r.key).join(", ")}`);
    console.log("");
    console.log("    불일치는 둘 중 하나다.");
    console.log("      · 받은 CSV 가 봉인된 그 로그가 아니다 (파일이 다르거나 변조됐다)");
    console.log("      · 계산 규칙이 봉인 이후 바뀌었다 (그랬다면 과거 시즌 검증이 전부 깨진다)");
    if (bad.some((r) => r.key === "rankingHash") && !opts.showRanking) {
      console.log("");
      console.log("    순위 해시만 다르다면 --show-ranking 으로 원문을 찍어 비교해볼 것.");
    }
  }
  console.log(`${L}\n`);

  if (opts.showRanking) {
    console.log("최종 순위 해시의 원문 (workId:ratingMilli)\n");
    console.log(computed.rankingPreimage || "  (랭킹 대상 작품 없음)");
    console.log("");
  }
}

async function main() {
  let opts;
  try {
    opts = parseArgs(process.argv);
  } catch (e) {
    console.error(`오류: ${e.message}`);
    console.error(USAGE);
    process.exit(2);
  }

  if (opts.help) { console.log(USAGE); return; }

  const required = opts.dryRun ? [["csv", "--csv"]] : [["style", "--style"], ["season", "--season"], ["csv", "--csv"]];
  for (const [k, label] of required) {
    if (opts[k] === undefined) {
      console.error(`오류: ${label} 이 필요하다`);
      console.error(USAGE);
      process.exit(2);
    }
  }
  if (!fs.existsSync(opts.csv)) {
    console.error(`오류: CSV 를 찾을 수 없다 — ${path.resolve(opts.csv)}`);
    process.exit(2);
  }

  // --dry-run: 체인을 읽지 않고 계산만 한다.
  //
  // 봉인 전에도 쓸 데가 있어서 넣었다. sealSeason 에 넣을 값을 여기서 먼저 뽑아
  // 확인한다 — 봉인은 되돌릴 수 없으므로 틀린 값을 넣으면 그 시즌은 영구히 검증이
  // 안 되는 상태가 된다. 백엔드가 뽑은 CSV 가 읽히는지 미리 보는 용도이기도 하다.
  if (opts.dryRun) {
    let c;
    try {
      c = recompute(parseMatchesCsv(fs.readFileSync(opts.csv, "utf8")));
    } catch (e) {
      console.error(`오류: CSV 를 읽지 못했다 — ${e.message}`);
      process.exit(2);
    }

    if (opts.json) {
      console.log(JSON.stringify({
        datasetRoot: c.datasetRoot,
        eloParamsHash: c.eloParamsHash,
        rankingHash: c.rankingHash,
        matchCount: c.matchCount,
        workCount: c.workCount,
      }, null, 2));
      return;
    }

    const L = "─".repeat(72);
    console.log("");
    console.log(L);
    console.log(" 재계산 결과 (체인 조회 없음)");
    console.log(L);
    console.log(`  경기 로그      ${path.resolve(opts.csv)}`);
    console.log("");
    console.log(`  datasetRoot    ${c.datasetRoot}`);
    console.log(`  eloParamsHash  ${c.eloParamsHash}`);
    console.log(`  rankingHash    ${c.rankingHash}`);
    console.log(`  matchCount     ${c.matchCount}`);
    console.log(`  workCount      ${c.workCount}`);
    console.log(`  랭킹 노출 작품  ${c.ranked.length} / ${c.ratings.length}`);
    console.log("");
    console.log(L);
    console.log(" 이 값들이 그대로 sealSeason 의 인자가 된다.");
    console.log(" 봉인 후에는 --dry-run 없이 돌려서 체인 값과 대조한다.");
    console.log(L);
    console.log("");

    if (opts.showRanking) {
      console.log("최종 순위 해시의 원문 (workId:ratingMilli)");
      console.log("");
      console.log(c.rankingPreimage || "  (랭킹 대상 작품 없음)");
      console.log("");
    }
    return;
  }


  let sealed;
  try {
    sealed = await readSeason({
      styleId: opts.style,
      seasonNo: opts.season,
      rpcUrl: opts.rpc,
      address: registryAddress(opts.address),
    });
  } catch (e) {
    console.error(`오류: ${e.message}`);
    if (e.notSealed) {
      console.error("      봉인 전에는 대조할 기준값이 없다. 시즌 종료 후 다시 실행할 것.");
    }
    process.exit(2);
  }

  let computed;
  try {
    computed = recompute(parseMatchesCsv(fs.readFileSync(opts.csv, "utf8")));
  } catch (e) {
    console.error(`오류: CSV 를 읽지 못했다 — ${e.message}`);
    process.exit(2);
  }

  const rows = compare(sealed, computed);

  if (opts.json) {
    console.log(JSON.stringify({
      season: sealed,
      computed: {
        datasetRoot: computed.datasetRoot,
        eloParamsHash: computed.eloParamsHash,
        rankingHash: computed.rankingHash,
        matchCount: computed.matchCount,
        workCount: computed.workCount,
      },
      rows: rows.map(({ key, onchain, local, ok }) => ({ key, onchain, local, ok })),
      allMatch: rows.every((r) => r.ok),
    }, null, 2));
  } else {
    render(sealed, computed, rows, opts);
  }

  process.exit(rows.every((r) => r.ok) ? 0 : 1);
}

if (require.main === module) {
  main().catch((e) => {
    console.error(`예상치 못한 오류: ${e.message}`);
    process.exit(2);
  });
}

module.exports = { parseArgs, compare, registryAddress };
