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
const prove = require("./commands/prove");
const check = require("./commands/check");
const badges = require("./commands/badges");

const DEPLOYMENTS = path.join(__dirname, "..", "contracts", "deployments", "ssafy.json");

const COMMANDS = ["verify", "prove", "check", "badges"];

function parseArgs(argv) {
  const out = { rpc: DEFAULT_RPC, cmd: "verify" };
  let start = 2;
  if (COMMANDS.includes(argv[2])) {
    out.cmd = argv[2];
    start = 3;
  }
  for (let i = start; i < argv.length; i++) {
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
      case "--work": out.work = Number(next()); break;
      case "--out": out.out = next(); break;
      case "--proof": out.proof = next(); break;
      case "--list": out.list = true; break;
      case "--dry-run": out.dryRun = true; break;
      case "--show-ranking": out.showRanking = true; break;
      case "-h": case "--help": out.help = true; break;
      default: throw new Error(`모르는 옵션: ${a}`);
    }
  }
  return out;
}

const USAGE = `
봉인된 시즌 검증 — 체인의 봉인값과 경기 로그를 대조한다

  node verify.js         [옵션]     시즌 전체 대조
  node verify.js prove   [옵션]     작품 하나의 경기 증명 묶음을 만든다
  node verify.js check   [옵션]     증명 묶음을 대조한다 (경기 로그 불필요)
  node verify.js badges  [옵션]     그 시즌 배지를 받은 작품을 확인한다

전체 대조
  --csv <경로>      경기 로그 CSV (match_id,work_a,work_b,choice,voted_at)
  --style <n>       스타일 id        (--dry-run 이면 필요 없다)
  --season <n>      시즌 번호         (--dry-run 이면 필요 없다)
                    캘린더가 아니라 스타일별 순번이다
  --dry-run         체인을 읽지 않고 CSV 로 계산한 값만 출력한다.
                    봉인 전에 "무엇을 봉인할지" 확인하는 용도다 — 이 값들이
                    그대로 sealSeason 의 인자가 된다
  --show-ranking    순위 해시의 원문을 함께 출력한다 (불일치 원인 추적용)

prove — 증명 만들기 (전체 경기 로그가 있어야 한다)
  --style --season --csv 에 더해
  --work <n>        작품 id
  --out <경로>      증명 묶음을 파일로 저장한다

badges — 배지 확인하기 (그 시즌 표 수 상위 10%)
  --style --season --csv
  체인의 datasetRoot 와 CSV 의 머클루트가 같은지 먼저 보고,
  같을 때만 표를 센다. Elo 를 쓰지 않는다

check — 증명 확인하기 (경기 로그가 필요 없다)
  --proof <경로>    prove 로 만든 증명 묶음
  --list            경기를 한 줄씩 펼쳐 보여준다

공통
  --address <0x..>  SeasonRegistry 주소. 생략하면 deployments/ssafy.json 을 쓴다
  --rpc <url>       기본값 ${DEFAULT_RPC}
  --json            사람이 읽는 표 대신 JSON 으로 출력한다

종료 코드
  0  전부 일치      1  불일치      2  실행 오류(파일 없음·미봉인 등)
  3  나머지는 일치하나 대조할 값이 없는 항목이 있다 (규칙 이전에 봉인된 시즌)

★ prove/check 가 증명하는 것은 포함이지 완전성이 아니다. "이 경기가 기록에
  있다" 는 맞지만 "이 작품의 경기가 이게 전부다" 는 아니다 — 불리한 경기를
  빼고 묶음을 만들어도 남은 것들은 전부 통과한다. 완전성은 전체 대조로만 본다.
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
    // ★ voterAuditRoot 는 대조하지 않는다.
    //
    // 투표자 감사 로그(누가 언제 투표했는지의 별도 머클 트리)가 있어야 계산할 수 있는데
    // 그 트리를 만들지 않기로 했다(기술 스펙 2-1, 미채택). 현재 두 시즌 모두 0x00…00 으로
    // 봉인돼 있어 대조할 값 자체가 없다.
    //
    // 채택하게 되면 여기에 한 줄 추가하면 된다 — readSeason 은 이미 읽어오고 있다.
  ].map((r) => {
    const ok = r.onchain.toLowerCase() === r.local.toLowerCase();
    // ★ 「대조할 값이 없다」와 「값이 다르다」를 가른다 (차민지님 지적 2026-09-16).
    //
    //   rankingHash 계산 규칙은 2026-09-15 에 정해졌는데 styleId 255 · seasonNo 999001
    //   은 하루 먼저 봉인돼 0x00…00 이 박혔다. 되돌릴 수 없다.
    //
    //   이걸 불일치로 내면 읽는 사람한테 로그를 의심하라고 말하게 된다. 그 시즌은
    //   조작된 적이 없다. 사람이 할 행동이 다르므로 상태도 달라야 한다.
    const unset = !ok && r.key === "rankingHash" && /^0x0+$/i.test(r.onchain);
    return { ...r, ok, status: ok ? "match" : unset ? "unset" : "mismatch" };
  });
}

/** 대조 결과 기호. — 는 실패가 아니라 「대조할 값이 없다」다 */
const MARK = { match: "✅", mismatch: "❌", unset: "—" };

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
      `  ${r.label.padEnd(20)}  ${short(r.onchain).padEnd(22)}  ${short(r.local).padEnd(22)}  ${MARK[r.status]}`
    );
  }

  const bad = rows.filter((r) => r.status === "mismatch");
  const unset = rows.filter((r) => r.status === "unset");
  console.log(`\n${L}`);
  if (bad.length === 0 && unset.length > 0) {
    console.log(` ⚠ ${rows.length - unset.length}건 일치. ${unset.length}건은 대조할 값이 없다: ${unset.map((r) => r.key).join(", ")}`);
    console.log("");
    console.log("    불일치가 아니다. 온체인 값이 0x00…00 이라 맞춰볼 대상 자체가 없다.");
    console.log("    규칙이 정해지기 전에 봉인된 시즌이라 그렇고, 되돌릴 수 없다.");
    console.log("    경기 로그를 의심할 이유는 없다 — 나머지 항목은 전부 맞았다.");
    console.log("");
    console.log("    시연은 순위 해시까지 맞는 시즌으로 간다 (styleId 255 · seasonNo 9999).");
  } else if (bad.length === 0) {
    console.log(" ✅ 전부 일치. 봉인 이후 경기 로그가 바뀌지 않았다.");
    console.log("");
    console.log("    대조한 것은 위 5개다. voterAuditRoot 는 빠져 있다 — 투표자 감사");
    console.log("    로그가 있어야 계산할 수 있는데 그 트리를 만들지 않기로 했고(스펙 2-1),");
    console.log("    현재 봉인값도 0x00…00 이다.");
  } else {
    console.log(` ❌ ${bad.length}건 불일치: ${bad.map((r) => r.key).join(", ")}`);
    console.log("");
    console.log("    불일치는 둘 중 하나다.");
    console.log("      · 받은 CSV 가 봉인된 그 로그가 아니다 (파일이 다르거나 변조됐다)");
    console.log("      · 계산 규칙이 봉인 이후 바뀌었다 (그랬다면 과거 시즌 검증이 전부 깨진다)");
    if (unset.length > 0) {
      console.log("");
      console.log(`    다만 ${unset.map((r) => r.key).join(", ")} 은 불일치가 아니라 대조할 값이`);
      console.log("    없는 것이다 (규칙 이전에 봉인돼 0x00…00). 위 두 가지에 해당하지 않는다.");
    }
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

  // ── prove / check 분기 ────────────────────────────────────
  //
  // 두 명령의 차이가 이 기능의 요점이다.
  //   prove  전체 경기 로그가 있어야 한다 (트리를 세워야 형제 해시가 나온다)
  //   check  경기 로그가 필요 없다 (증명 파일 + 공개 RPC 만)
  if (opts.cmd === "prove") {
    for (const [k, label] of [["style", "--style"], ["season", "--season"], ["csv", "--csv"], ["work", "--work"]]) {
      if (opts[k] === undefined) {
        console.error(`오류: prove 에는 ${label} 이 필요하다`);
        process.exit(2);
      }
    }
    if (!fs.existsSync(opts.csv)) {
      console.error(`오류: CSV 를 찾을 수 없다 — ${path.resolve(opts.csv)}`);
      process.exit(2);
    }
    try {
      prove.run(opts, registryAddress(opts.address));
    } catch (e) {
      console.error(`오류: ${e.message}`);
      process.exit(2);
    }
    return;
  }

  if (opts.cmd === "check") {
    if (!opts.proof) {
      console.error("오류: check 에는 --proof 가 필요하다");
      process.exit(2);
    }
    if (!fs.existsSync(opts.proof)) {
      console.error(`오류: 증명 파일을 찾을 수 없다 — ${path.resolve(opts.proof)}`);
      process.exit(2);
    }
    await check.run(opts);
    return;
  }

  if (opts.cmd === "badges") {
    for (const [k, label] of [["style", "--style"], ["season", "--season"], ["csv", "--csv"]]) {
      if (opts[k] === undefined) {
        console.error(`오류: badges 에는 ${label} 이 필요하다`);
        process.exit(2);
      }
    }
    if (!fs.existsSync(opts.csv)) {
      console.error(`오류: CSV 를 찾을 수 없다 — ${path.resolve(opts.csv)}`);
      process.exit(2);
    }
    await badges.run(opts, registryAddress(opts.address));
    return;
  }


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
      rows: rows.map(({ key, onchain, local, ok, status }) => ({ key, onchain, local, ok, status })),
      allMatch: rows.every((r) => r.ok),
      unverifiable: rows.filter((r) => r.status === "unset").map((r) => r.key),
    }, null, 2));
  } else {
    render(sealed, computed, rows, opts);
  }

  // 0 전부 일치 · 1 불일치 · 3 나머지는 맞으나 대조할 값이 없는 항목이 있다.
  // 3 을 0 으로 내면 「검증됐다」가 되는데 그 시즌은 순위를 확인한 적이 없다.
  // 1 로 내면 조작을 의심하게 된다. 둘 다 사실과 다르다.
  if (rows.some((r) => r.status === "mismatch")) process.exit(1);
  process.exit(rows.some((r) => r.status === "unset") ? 3 : 0);
}

if (require.main === module) {
  main().catch((e) => {
    console.error(`예상치 못한 오류: ${e.message}`);
    process.exit(2);
  });
}

module.exports = { parseArgs, compare, registryAddress };
