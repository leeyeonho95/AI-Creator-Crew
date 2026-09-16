// 데모 시즌 봉인. 검증 CLI 를 종단으로 돌려보기 위한 것이다.
//
//   node scripts/seal-demo-season.js            무엇을 봉인할지만 출력 (기본)
//   node scripts/seal-demo-season.js --send     실제로 봉인한다
//
// ⚠ 봉인은 되돌릴 수 없다. (styleId, seasonNo) 조합 하나가 영구히 소모된다.
//   그래서 기본 동작을 dry-run 으로 두고, --send 를 명시해야만 트랜잭션을 보낸다.
//
// styleId 255 · seasonNo 9999 를 쓴다. 둘 다 실제 범위 밖이다 — 스타일은 8종이고
// (기술 스펙 419), 시즌은 달력 월마다 1씩 오른다. 진짜 스타일의 이력에 가짜 시즌을
// 끼워 넣지 않으려는 것이다. SeasonSealed 이벤트를 styleId 로 긁으면 실제 스타일의
// 목록에 데모가 섞여 보이기 때문이다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const { ethers } = require("ethers");

const { recompute } = require("../lib/recompute");
const { parseMatchesCsv } = require("../lib/csv");
const { DEFAULT_RPC, CHAIN_ID } = require("../lib/season");

const DEMO_STYLE = 255;
const DEMO_SEASON = 9999;

const CSV = path.join(__dirname, "..", "test", "fixtures", "golden.csv");
const DEPLOYMENTS = path.join(__dirname, "..", "..", "contracts", "deployments", "ssafy.json");
const KEY_ENV = path.join(__dirname, "..", "..", "listener", ".env");

const SEAL_ABI = [
  "function sealSeason(uint8 styleId, uint32 seasonNo, uint40 startsAt, uint40 endsAt, uint32 matchCount, uint32 workCount, bytes32 datasetRoot, bytes32 eloParamsHash, bytes32 rankingHash, bytes32 voterAuditRoot) returns (bytes32)",
  "function isSealed(uint8 styleId, uint32 seasonNo) view returns (bool)",
];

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

async function main() {
  const send = process.argv.includes("--send");

  const matches = parseMatchesCsv(fs.readFileSync(CSV, "utf8"));
  const c = recompute(matches);

  // 기간은 경기 로그에서 뽑는다. 임의로 넣으면 "봉인값이 로그와 무관하다" 는 예가 된다.
  const votedAt = c.normalized.map((m) => Number(m.votedAt));
  const startsAt = Math.min(...votedAt);
  const endsAt = Math.max(...votedAt);

  const address = JSON.parse(fs.readFileSync(DEPLOYMENTS, "utf8")).contracts.SeasonRegistry;

  console.log("\n" + "═".repeat(70));
  console.log(" 데모 시즌 봉인" + (send ? "" : "  (dry-run — 아직 안 보냄)"));
  console.log("═".repeat(70));
  console.log(`  SeasonRegistry  ${address}`);
  console.log(`  styleId         ${DEMO_STYLE}   (실제 스타일 8종의 범위 밖)`);
  console.log(`  seasonNo        ${DEMO_SEASON}   (달력 월 기준 도달 불가)`);
  console.log(`  기간            ${kst(startsAt)}  →  ${kst(endsAt)}`);
  console.log(`  matchCount      ${c.matchCount}`);
  console.log(`  workCount       ${c.workCount}`);
  console.log(`  datasetRoot     ${c.datasetRoot}`);
  console.log(`  eloParamsHash   ${c.eloParamsHash}`);
  console.log(`  rankingHash     ${c.rankingHash}`);
  console.log(`  voterAuditRoot  0x00…00   (미채택 — 기술 스펙 §2-1)`);

  const provider = new ethers.JsonRpcProvider(DEFAULT_RPC, { chainId: CHAIN_ID, name: "ssafy" });
  const registry = new ethers.Contract(address, SEAL_ABI, provider);

  if (await registry.isSealed(DEMO_STYLE, DEMO_SEASON)) {
    console.log("\n  이미 봉인돼 있다. 재봉인은 컨트랙트가 막는다(AlreadySealed).");
    console.log("  검증만 돌려보려면:");
    console.log(`    node verify.js --style ${DEMO_STYLE} --season ${DEMO_SEASON} --csv test/fixtures/golden.csv\n`);
    return;
  }

  if (!send) {
    console.log("\n" + "─".repeat(70));
    console.log("  실제로 봉인하려면 --send 를 붙일 것.");
    console.log("  ⚠ 되돌릴 수 없다. 이 (styleId, seasonNo) 조합은 영구히 소모된다.");
    console.log("─".repeat(70) + "\n");
    return;
  }

  const signer = new ethers.Wallet(readKey(), provider);
  const args = [
    DEMO_STYLE, DEMO_SEASON, startsAt, endsAt,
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
  console.log(`   node verify.js --style ${DEMO_STYLE} --season ${DEMO_SEASON} --csv test/fixtures/golden.csv`);
  console.log("═".repeat(70) + "\n");
}

main().catch((e) => {
  console.error(`\n오류: ${e.shortMessage || e.message}\n`);
  process.exit(1);
});
