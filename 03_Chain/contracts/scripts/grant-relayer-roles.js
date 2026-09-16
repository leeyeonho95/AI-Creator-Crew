// 릴레이어 주소에 온체인 권한 4종을 부여한다.
//
//   RELAYER_ADDRESS=0x... npx hardhat run scripts/grant-relayer-roles.js --network ssafy
//   RELAYER_ADDRESS=0x... SEND=1 npx hardhat run scripts/grant-relayer-roles.js --network ssafy
//
// 기본은 dry-run 이다. SEND=1 을 붙여야 실제로 보낸다.
//
// 리스너가 서명하는 함수는 일곱 개이고 네 컨트랙트에 걸쳐 있다. SEALER 하나만
// 주면 리스너는 기동하지만 보상·작품·멘토링 호출이 전부 revert 한다.
//
//   SeasonRegistry    SEALER_ROLE          sealSeason · sealDailyCheckpoint
//   CrewToken         REWARD_MINTER_ROLE   claimSessionReward · claimGameReward · claimAccruedReward
//   WorkRegistry      ORACLE_ROLE          register
//   MentoringEscrow   ORACLE_ROLE          release
//
// ⚠ admin 권한은 주지 않는다. 서버에 두는 키가 권한 회수까지 쥐면, 그 키가 샜을 때
//   되돌릴 방법이 없어진다. admin 은 배포자 지갑에 남긴다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const { ethers, network } = require("hardhat");

const DEPLOYMENTS = path.join(__dirname, "..", "deployments", "ssafy.json");

const GRANTS = [
  { contract: "SeasonRegistry", key: "SeasonRegistry", role: "SEALER_ROLE", why: "시즌 봉인 · 일 체크포인트" },
  { contract: "CrewToken", key: "CrewToken", role: "REWARD_MINTER_ROLE", why: "활동 보상 3종" },
  { contract: "WorkRegistry", key: "WorkRegistry", role: "ORACLE_ROLE", why: "작품 지문 등록" },
  { contract: "MentoringEscrow", key: "MentoringEscrow", role: "ORACLE_ROLE", why: "멘토링 예치금 지급" },
];

async function main() {
  const relayer = process.env.RELAYER_ADDRESS;
  const send = process.env.SEND === "1";

  if (!ethers.isAddress(relayer)) {
    console.error("오류: RELAYER_ADDRESS 가 0x 주소여야 한다");
    console.error("      RELAYER_ADDRESS=0x... npx hardhat run scripts/grant-relayer-roles.js --network ssafy");
    process.exit(2);
  }

  const [admin] = await ethers.getSigners();
  const addrs = JSON.parse(fs.readFileSync(DEPLOYMENTS, "utf8")).contracts;

  const L = "═".repeat(70);
  console.log(`\n${L}`);
  console.log(` 릴레이어 권한 부여${send ? "" : "  (dry-run — 아직 안 보냄)"}`);
  console.log(L);
  console.log(`  네트워크     ${network.name}`);
  console.log(`  서명 지갑    ${admin.address}  (admin)`);
  console.log(`  대상 주소    ${relayer}`);

  if (relayer.toLowerCase() === admin.address.toLowerCase()) {
    console.log("\n  ⚠ 대상이 admin 과 같은 주소다. 권한을 나누는 의미가 없다.");
  }

  let pending = 0;

  for (const g of GRANTS) {
    const address = addrs[g.key];
    if (!address) {
      console.log(`\n  ✗ ${g.contract}: deployments/ssafy.json 에 주소가 없다`);
      continue;
    }

    const c = await ethers.getContractAt(g.contract, address);
    const roleHash = await c[g.role]();
    const already = await c.hasRole(roleHash, relayer);

    console.log(`\n  ${g.contract}  ${g.role}`);
    console.log(`    ${g.why}`);
    console.log(`    주소   ${address}`);

    if (already) {
      console.log("    상태   이미 있음 — 건너뛴다");
      continue;
    }

    // admin 이 정말 줄 수 있는 권한인지 먼저 본다. 없으면 트랜잭션이 revert 한다.
    const adminRole = await c.getRoleAdmin(roleHash);
    if (!(await c.hasRole(adminRole, admin.address))) {
      console.log(`    ✗ 서명 지갑에 이 역할의 관리 권한이 없다 (adminRole ${adminRole})`);
      continue;
    }

    pending += 1;

    if (!send) {
      console.log("    상태   부여 예정");
      continue;
    }

    const tx = await c.grantRole(roleHash, relayer);
    const receipt = await tx.wait();
    const ok = await c.hasRole(roleHash, relayer);
    console.log(`    tx     ${tx.hash}`);
    console.log(`    블록   ${receipt.blockNumber}   확인 ${ok ? "✅" : "❌"}`);
  }

  console.log(`\n${L}`);
  if (!send) {
    console.log(` 부여할 것 ${pending}건. 실제로 보내려면 SEND=1 을 붙일 것.`);
    console.log(" 되돌리려면 revokeRole 을 admin 으로 부르면 된다 — 봉인과 달리 되돌릴 수 있다.");
  } else if (pending === 0) {
    console.log(" 새로 부여한 것 없음. 전부 이미 갖고 있다.");
  } else {
    console.log(` ${pending}건 부여 완료. 리스너를 이 키로 기동할 수 있다.`);
    console.log("");
    console.log(" admin 권한은 주지 않았다 — 배포자 지갑에 남아 있다.");
    console.log(" 릴레이어 키가 새면 admin 으로 revokeRole 해서 끊을 수 있다.");
  }
  console.log(`${L}\n`);
}

main().catch((e) => {
  console.error(`\n오류: ${e.shortMessage || e.message}\n`);
  process.exit(1);
});
