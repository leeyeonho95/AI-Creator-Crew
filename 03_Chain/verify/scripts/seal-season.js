// 시즌 봉인.
//
//   node scripts/seal-season.js                                    데모 시즌(255/9999) dry-run
//   node scripts/seal-season.js --style 1 --season 1 --csv <경로>   무엇을 봉인할지만 출력
//   node scripts/seal-season.js --style 1 --season 1 --month 2026-06 --csv <경로> //        --send --i-know-its-real
//
// ★ 실제 스타일에는 --month YYYY-MM 이 필수다 (2026-09-22).
//
//   화면과 백엔드가 시즌을 **KST 달력 월**로 본다. 월별 랭킹이 YearMonth + Asia/Seoul
//   로 집계하고, 경기 로그 API 도 /api/seasons/matches?style=&month= 로 같은 경계를
//   쓴다. 프론트는 온체인 startsAt/endsAt 에서 달을 계산해 그 CSV 를 받는다.
//
//   그래서 startsAt/endsAt 이 정확한 월 경계여야 한다. 첫·마지막 투표 시각으로
//   봉인하면 프론트가 「달력 월 시즌이 아니다」로 보고 경기 로그를 열지 않는다.
//
//   ⚠ 이미 봉인된 데모 3건(9001~9003)은 그 전 방식이라 월 경계가 아니다. 재봉인이
//     불가능하므로 저장소 CSV 를 쓰는 경로가 영구히 남는다.
//
//   시즌 경계의 정본은 온체인 startsAt/endsAt 이다. DB 에 seasons 테이블이나
//   votes.season_id 를 두지 않는 이유가 그것이다 — 기록이 둘이면 서로 다툰다.
//
//   ⚠ 시즌 주기를 4주 등으로 바꾸면 이 계약과 랭킹 집계가 같이 바뀐다. 달력 월은
//     이제 운영값이 아니라 계약이다.
//
// ⚠ 봉인은 되돌릴 수 없다. (styleId, seasonNo) 조합 하나가 영구히 소모된다.
//   그래서 기본 동작을 dry-run 으로 두고, --send 를 명시해야만 트랜잭션을 보낸다.
//
// 기본값은 styleId 255 · seasonNo 9999 다. 둘 다 실제 범위 밖이다 — 실제 화풍은 7종이고
// (-245 확정, 기술 스펙 419), 시즌은 달력 월마다 1씩 오른다. 진짜 스타일의 이력에 가짜 시즌을
// 끼워 넣지 않으려는 것이다. SeasonSealed 이벤트를 styleId 로 긁으면 실제 스타일의
// 목록에 데모가 섞여 보이기 때문이다.
//
// ★ 실제 스타일(255 외 전부)도 봉인할 수 있게 열었다 — 시연에서 멘토 자격을 보여주려면
//   진짜 스타일의 시즌이 봉인돼 있어야 한다(#167, 2026-09-16). 다만 실제 스타일은
//   틀린 값으로 한 번 나가면 그 시즌이 영구히 검증 불능이 되므로 --i-know-its-real
//   을 추가로 요구한다. 데모 번호에는 요구하지 않는다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const { ethers } = require("ethers");

const { recompute } = require("../lib/recompute");
const { parseMatchesCsv } = require("../lib/csv");
const { DEFAULT_RPC, CHAIN_ID } = require("../lib/season");

const DEMO_STYLE = 255;
const DEMO_SEASON = 9999;

const DEFAULT_CSV = path.join(__dirname, "..", "test", "fixtures", "golden.csv");
const DEPLOYMENTS = path.join(__dirname, "..", "..", "contracts", "deployments", "ssafy.json");
const KEY_ENV = path.join(__dirname, "..", "..", "listener", ".env");

const SEAL_ABI = [
  "function sealSeason(uint8 styleId, uint32 seasonNo, uint40 startsAt, uint40 endsAt, uint32 matchCount, uint32 workCount, bytes32 datasetRoot, bytes32 eloParamsHash, bytes32 rankingHash, bytes32 voterAuditRoot) returns (bytes32)",
  "function isSealed(uint8 styleId, uint32 seasonNo) view returns (bool)",
];

/** verify.js 와 같은 플래그 이름을 쓴다. 두 CLI 를 번갈아 치면서 헷갈리면 안 된다. */
function parseArgs(argv) {
  const out = { style: DEMO_STYLE, season: DEMO_SEASON, csv: DEFAULT_CSV };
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
      case "--send": out.send = true; break;
      case "--month": out.month = next(); break;
      case "--i-know-its-real": out.realOk = true; break;
      default: throw new Error(`모르는 옵션: ${a}`);
    }
  }
  if (!Number.isInteger(out.style) || out.style < 0 || out.style > 255) {
    throw new Error(`--style 은 0~255 의 정수여야 한다 (받은 값 ${out.style})`);
  }
  if (!Number.isInteger(out.season) || out.season < 0) {
    throw new Error(`--season 은 0 이상의 정수여야 한다 (받은 값 ${out.season})`);
  }
  if (!fs.existsSync(out.csv)) throw new Error(`CSV 가 없다: ${out.csv}`);
  return out;
}

/** 실제 스타일이냐, 시연용이냐.
 *
 *  **범위로 판별하지 않는다. 시연용 255 만 아니면 실제 스타일이다.**
 *
 *  2026-09-22 까지 `1 <= id <= 7` 이었는데 **틀렸다.** 실제 화풍 id 는 연속이 아니다 —
 *  V4 가 style-1~8 을 심고, V10 이 7·8 을 내리고 픽셀아트를 새로 넣어 id 9 가 됐다
 *  (V12 가 code 를 `style-9` 로 맞췄다). 지금 활성 화풍은 **1·2·3·4·5·6·9** 다.
 *  「7종」은 개수지 범위가 아니었다.
 *
 *  그래서 **픽셀아트(9) 가 시연용으로 분류돼 --month 없이 봉인됐다.** 그러면 화면이
 *  그 시즌을 달력 월 시즌으로 안 보고 경기 로그를 영영 못 연다. 봉인은 되돌릴 수 없다.
 *
 *  범위 대신 255 만 제외하는 이유가 이것이다 — 모르는 id 가 생기면 느슨한 쪽(시연)이
 *  아니라 엄한 쪽(실제)으로 떨어져야 안전하다. 화풍이 늘어도 여기를 고칠 일이 없다. */
const isRealStyle = (styleId) => styleId !== DEMO_STYLE;

/** 개인키는 파일에서만 읽는다. 인자로 받지 않는다 — 셸 히스토리에 남는다. */
function readKey() {
  if (!fs.existsSync(KEY_ENV)) {
    throw new Error(`${KEY_ENV} 가 없다. listener/.env.example 을 복사해서 채울 것`);
  }
  const line = fs.readFileSync(KEY_ENV, "utf8")
    .split(/\r?\n/)
    .find((l) => l.startsWith("ADMIN_PRIVATE_KEY="));
  const v = line ? line.slice("ADMIN_PRIVATE_KEY=".length).trim() : "";
  if (!/^0x[0-9a-fA-F]{64}$/.test(v)) {
    throw new Error("listener/.env 의 ADMIN_PRIVATE_KEY 가 비었거나 형식이 아니다");
  }
  return v;
}

const kst = (s) =>
  new Date((s + 9 * 3600) * 1000).toISOString().replace("T", " ").slice(0, 19) + " KST";

/** KST 달력 월의 경계. startsAt 은 1일 00:00:00, endsAt 은 **다음 달 1일 00:00:00**.
 *
 *  ★ endsAt 은 배타적이다 (exclusive). 말일 23:59:59 가 아니다.
 *
 *  백엔드가 voted_at >= from AND voted_at < to 로 자르고(to = 다음 달 1일), 프론트도
 *  endsAt === 다음 달 1일 00:00:00 일 때만 그 달의 경기 로그 API 를 연다. 1초라도
 *  어긋나면 화면이 「경기 로그가 아직 공개되지 않았습니다」로 막는다.
 *
 *  ★ 2026-09-22. 그 전에는 경기 로그의 voted_at 최소·최대를 그대로 썼는데, 화면과
 *  백엔드가 「달력 월 경계」를 전제해서 실제 스타일을 그렇게 봉인하면 프론트가
 *  달력 월 시즌이 아니라고 판단해 로그를 열지 않는다.
 *
 *  시즌 경계의 정본은 온체인 startsAt/endsAt 이다. DB 에 seasons 테이블이나
 *  votes.season_id 를 두지 않는 이유가 그것이다 — 기록이 둘이면 서로 다툰다.
 *
 *  KST = UTC+9. 윤초도 서머타임도 없어서 고정 오프셋으로 충분하다. */
function monthBounds(month) {
  const m = /^(\d{4})-(\d{2})$/.exec(month);
  if (!m) throw new Error(`--month 는 YYYY-MM 이어야 한다 (받은 값 ${month})`);
  const year = Number(m[1]);
  const mon = Number(m[2]);
  if (mon < 1 || mon > 12) throw new Error(`--month 의 달이 1~12 가 아니다 (받은 값 ${month})`);
  const startsAt = Date.UTC(year, mon - 1, 1) / 1000 - KST_OFFSET;
  const endsAt = Date.UTC(year, mon, 1) / 1000 - KST_OFFSET;
  return { startsAt, endsAt, label: month };
}

const KST_OFFSET = 9 * 3600;

async function main() {
  const opts = parseArgs(process.argv);
  const { style, season, csv, send, month } = opts;
  const real = isRealStyle(style);

  const matches = parseMatchesCsv(fs.readFileSync(csv, "utf8"));
  const c = recompute(matches);

  const votedAt = c.normalized.map((m) => Number(m.votedAt));
  const first = Math.min(...votedAt);
  const last = Math.max(...votedAt);

  // ★ 실제 스타일은 --month 가 필수다. 화면·백엔드가 달력 월 경계를 전제하므로
  //   첫·마지막 투표 시각으로 봉인하면 그 시즌의 로그를 열 수 없게 된다.
  if (real && !month) {
    console.error("\n실제 스타일은 --month YYYY-MM 이 필요하다.");
    console.error("  화면과 백엔드가 KST 달력 월 경계를 전제한다 — 첫·마지막 투표 시각으로");
    console.error("  봉인하면 프론트가 달력 월 시즌이 아니라고 보고 경기 로그를 열지 않는다.");
    process.exit(2);
  }

  let startsAt;
  let endsAt;
  let periodNote;
  if (month) {
    const b = monthBounds(month);
    startsAt = b.startsAt;
    endsAt = b.endsAt;
    periodNote = `${b.label} KST 달력 월`;

    // 로그가 그 달을 벗어나면 봉인값과 기간이 어긋난다. 봉인은 되돌릴 수 없다.
    if (first < startsAt || last >= endsAt) {
      console.error(`
경기 로그가 ${month} 밖으로 나간다.`);
      console.error(`    월 경계   ${kst(startsAt)}  →  ${kst(endsAt)}`);
      console.error(`    로그 범위  ${kst(first)}  →  ${kst(last)}`);
      console.error("  다른 달의 경기가 섞였거나 --month 가 틀렸다.");
      process.exit(2);
    }

    // 아직 끝나지 않은 달을 봉인하면 남은 투표가 영영 그 시즌에 못 들어간다.
    const now = Math.floor(Date.now() / 1000);
    if (now < endsAt) {
      console.error(`
${month} 은 아직 끝나지 않았다 (지금 ${kst(now)}).`);
      console.error("  봉인은 되돌릴 수 없어서, 지금 봉인하면 남은 투표가 영영 이 시즌에");
      console.error("  들어가지 못한다. 달이 끝난 뒤에 봉인할 것.");
      process.exit(2);
    }
  } else {
    // 데모 번호는 달력 월에 매이지 않는다. 로그에서 그대로 뽑는다.
    startsAt = first;
    endsAt = last;
    periodNote = "경기 로그의 첫·마지막 투표 (데모)";
  }

  const address = JSON.parse(fs.readFileSync(DEPLOYMENTS, "utf8")).contracts.SeasonRegistry;

  console.log("\n" + "═".repeat(70));
  console.log(" 시즌 봉인" + (send ? "" : "  (dry-run — 아직 안 보냄)"));
  console.log("═".repeat(70));
  console.log(`  SeasonRegistry  ${address}`);
  console.log(`  styleId         ${style}   ${real ? "⚠ 실제 스타일이다" : "(시연용)"}`);
  console.log(`  seasonNo        ${season}`);
  console.log(`  경기 로그       ${path.relative(process.cwd(), csv)}`);
  console.log(`  기간            ${kst(startsAt)}  →  ${kst(endsAt)}`);
  console.log(`                  ${periodNote}`);
  console.log(`  matchCount      ${c.matchCount}`);
  console.log(`  workCount       ${c.workCount}`);
  console.log(`  datasetRoot     ${c.datasetRoot}`);
  console.log(`  eloParamsHash   ${c.eloParamsHash}`);
  console.log(`  rankingHash     ${c.rankingHash}`);
  console.log(`  voterAuditRoot  0x00…00   (미채택 — 기술 스펙 §2-1)`);

  const provider = new ethers.JsonRpcProvider(DEFAULT_RPC, { chainId: CHAIN_ID, name: "ssafy" });
  const registry = new ethers.Contract(address, SEAL_ABI, provider);

  if (await registry.isSealed(style, season)) {
    console.log("\n  이미 봉인돼 있다. 재봉인은 컨트랙트가 막는다(AlreadySealed).");
    console.log("  검증만 돌려보려면:");
    console.log(`    node verify.js --style ${style} --season ${season} --csv ${path.relative(process.cwd(), csv)}\n`);
    return;
  }

  if (!send) {
    console.log("\n" + "─".repeat(70));
    console.log("  실제로 봉인하려면 --send 를 붙일 것.");
    if (real) console.log("  실제 스타일이라 --i-know-its-real 도 같이 필요하다.");
    console.log("  ⚠ 되돌릴 수 없다. 이 (styleId, seasonNo) 조합은 영구히 소모된다.");
    console.log("─".repeat(70) + "\n");
    return;
  }

  // 실제 스타일은 틀린 값으로 한 번 나가면 그 시즌이 영구히 검증 불능이 된다.
  // --send 하나로는 부족하다 — 데모 번호를 지우는 것과 무게가 다르다.
  if (real && !opts.realOk) {
    console.error(`\n  styleId ${style} 은 실제 스타일이다(시연용 255 이 아니다). --i-know-its-real 을 같이 줄 것.`);
    console.error("  틀린 값으로 봉인되면 그 시즌은 영구히 검증 불능이 된다.\n");
    process.exit(1);
  }

  const signer = new ethers.Wallet(readKey(), provider);
  const args = [
    style, season, startsAt, endsAt,
    c.matchCount, c.workCount,
    c.datasetRoot, c.eloParamsHash, c.rankingHash, ethers.ZeroHash,
  ];

  // 보내기 전에 eth_call 로 먼저 돌린다. revert 하면 트랜잭션을 만들지 않는다.
  const signed = registry.connect(signer);
  try {
    await signed.sealSeason.staticCall(...args);
  } catch (e) {
    console.error(`\n  dry-run 실패: ${e.shortMessage || e.message}`);
    console.error("  트랜잭션을 보내지 않았다.\n");
    process.exit(1);
  }

  console.log("\n  전송 중...");
  const tx = await signed.sealSeason(...args);
  console.log(`  txHash    ${tx.hash}`);
  const receipt = await tx.wait();
  console.log(`  블록      ${receipt.blockNumber}`);
  console.log(`  가스      ${receipt.gasUsed}  (gasPrice 0 — 비용 없음)`);

  console.log("\n" + "═".repeat(70));
  console.log(" 봉인 완료. 이제 검증 CLI 를 종단으로 돌릴 수 있다.");
  console.log(`   node verify.js --style ${style} --season ${season} --csv ${path.relative(process.cwd(), csv)}`);
  console.log("═".repeat(70) + "\n");
}

main().catch((e) => {
  console.error(`\n오류: ${e.shortMessage || e.message}\n`);
  process.exit(1);
});
