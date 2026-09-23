// 한 주소에서 온체인 운영 권한 4종을 회수한다. `grant-relayer-roles.js` 의 거울이다.
//
//   TARGET_ADDRESS=0x... npx hardhat run scripts/revoke-roles.js --network ssafy
//   TARGET_ADDRESS=0x... SEND=1 npx hardhat run scripts/revoke-roles.js --network ssafy
//
// 기본은 dry-run 이다. SEND=1 을 붙여야 실제로 보낸다.
//
// 쓰는 자리가 둘이다.
//
//   (A) 외부 피드백 참여자에게 공개하기 전 — 배포자에게서 회수한다.
//       설계 의도는 「admin 은 권한을 주고 뺄 뿐, 직접 운영하지 않는다」인데
//       시연 준비 동안 MetaMask 로 직접 봉인하려고 배포자에게 4종을 남겨뒀다.
//       실제 사용자를 받기 전에 좁힌다.
//
//   (B) 릴레이어 키가 샜을 때 — 릴레이어에게서 회수한다.
//       서버에 두는 키에 admin 을 주지 않은 것이 이걸 위해서다.
//
// ★ admin 은 건드리지 않는다. 아래 목록에 ADMIN_ROLE 도 DEFAULT_ADMIN_ROLE 도 없다.
//   admin 을 잃으면 다시 부여할 수단까지 사라져서 되돌릴 방법이 없어진다.
//   회수는 봉인과 달리 되돌릴 수 있는 작업이어야 한다.
//
// ★ 스스로 잠그지 않는다. 회수 전에 **다른 주소가 그 역할을 갖고 있는지** 확인하고,
//   아무도 안 남으면 그 항목을 건너뛴다. 예컨대 배포자와 릴레이어 양쪽에서 SEALER 를
//   빼면 시즌을 영영 봉인할 수 없다 — 컨트랙트에 복구 경로가 없다.
//
//   컨트랙트가 AccessControl(열거형 아님)이라 "몇 명이 갖고 있나"를 셀 수 없다.
//   그래서 deployments/ssafy.json 의 admin·relayer 중 대상이 아닌 쪽을 "남는 쪽"으로
//   보고 직접 hasRole 을 묻는다. KEEPER_ADDRESS 로 덮어쓸 수 있다.
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const { ethers, network } = require("hardhat");

const DEPLOYMENTS = path.join(__dirname, "..", "deployments", "ssafy.json");

// grant-relayer-roles.js 의 GRANTS 와 같은 순서·같은 항목이어야 한다.
// 한쪽에만 있는 역할이 생기면 부여와 회수가 비대칭이 된다.
const REVOKES = [
  { contract: "SeasonRegistry", key: "SeasonRegistry", role: "SEALER_ROLE", lost: "시즌 봉인 · 일 체크포인트" },
  { contract: "CrewToken", key: "CrewToken", role: "REWARD_MINTER_ROLE", lost: "활동 보상 3종 발행" },
  { contract: "WorkRegistry", key: "WorkRegistry", role: "ORACLE_ROLE", lost: "작품 지문 등록" },
  { contract: "MentoringEscrow", key: "MentoringEscrow", role: "ORACLE_ROLE", lost: "멘토링 예치금 지급" },
];

async function main() {
  const target = process.env.TARGET_ADDRESS;
  const send = process.env.SEND === "1";

  if (!ethers.isAddress(target)) {
    console.error("오류: TARGET_ADDRESS 가 0x 주소여야 한다");
    console.error("      TARGET_ADDRESS=0x... npx hardhat run scripts/revoke-roles.js --network ssafy");
    process.exit(2);
  }

  const [admin] = await ethers.getSigners();
  const deployments = JSON.parse(fs.readFileSync(DEPLOYMENTS, "utf8"));
  const addrs = deployments.contracts;
  const roles = deployments.roles || {};

  // 남는 쪽을 정한다. 대상이 배포자면 릴레이어가, 릴레이어면 배포자가 남는 쪽이다.
  const eq = (a, b) => a && b && a.toLowerCase() === b.toLowerCase();
  let keeper = process.env.KEEPER_ADDRESS;
  if (!keeper) {
    if (eq(target, roles.admin)) keeper = roles.relayer;
    else if (eq(target, roles.relayer)) keeper = roles.admin;
  }

  const L = "═".repeat(70);
  console.log(`\n${L}`);
  console.log(` 운영 권한 회수${send ? "" : "  (dry-run — 아직 안 보냄)"}`);
  console.log(L);
  console.log(`  네트워크     ${network.name}`);
  console.log(`  서명 지갑    ${admin.address}  (admin)`);
  console.log(`  회수 대상    ${target}`);
  console.log(`  남는 쪽      ${keeper || "(모름 — KEEPER_ADDRESS 를 지정할 것)"}`);
  console.log("");
  console.log("  admin 은 건드리지 않는다. 아래 4종만 본다.");

  if (!keeper) {
    console.error("\n  ✗ 남는 쪽을 알 수 없어 중단한다.");
    console.error("    deployments/ssafy.json 의 roles.admin·roles.relayer 중 어느 쪽도 대상이 아니다.");
    console.error("    KEEPER_ADDRESS=0x... 로 직접 지정할 것 — 회수 후에도 그 역할을 갖고 있어야 하는 주소다.");
    process.exit(2);
  }

  if (eq(keeper, target)) {
    console.error("\n  ✗ 남는 쪽이 대상과 같은 주소다. 회수하면 아무도 안 남는다.");
    process.exit(2);
  }

  let pending = 0;
  let blocked = 0;

  for (const r of REVOKES) {
    const address = addrs[r.key];
    console.log(`\n  ${r.contract}  ${r.role}`);
    console.log(`    잃는 것  ${r.lost}`);

    if (!address) {
      console.log("    ✗ deployments/ssafy.json 에 주소가 없다");
      blocked += 1;
      continue;
    }

    const c = await ethers.getContractAt(r.contract, address);
    const roleHash = await c[r.role]();

    if (!(await c.hasRole(roleHash, target))) {
      console.log("    상태     대상에게 없음 — 건너뛴다");
      continue;
    }

    // 서명 지갑이 이 역할의 관리 권한을 갖고 있어야 revokeRole 이 통과한다.
    const adminRole = await c.getRoleAdmin(roleHash);
    if (!(await c.hasRole(adminRole, admin.address))) {
      console.log(`    ✗ 서명 지갑에 이 역할의 관리 권한이 없다 (adminRole ${adminRole})`);
      blocked += 1;
      continue;
    }

    // ★ 자물쇠 검사. 남는 쪽이 이 역할을 갖고 있지 않으면 회수하지 않는다.
    //   회수해버리면 이 컨트랙트의 해당 기능을 부를 수 있는 사람이 없어진다.
    if (!(await c.hasRole(roleHash, keeper))) {
      console.log(`    ✗ 남는 쪽(${keeper}) 도 이 역할이 없다 — 회수하면 아무도 못 부른다. 건너뛴다`);
      blocked += 1;
      continue;
    }

    pending += 1;

    if (!send) {
      console.log("    상태     회수 예정  (남는 쪽이 갖고 있는 것 확인함)");
      continue;
    }

    const tx = await c.revokeRole(roleHash, target);
    const receipt = await tx.wait();
    const gone = !(await c.hasRole(roleHash, target));
    const kept = await c.hasRole(roleHash, keeper);
    console.log(`    tx       ${tx.hash}`);
    console.log(`    블록     ${receipt.blockNumber}   회수 ${gone ? "✅" : "❌"}   남는 쪽 ${kept ? "✅" : "❌"}`);
  }

  console.log(`\n${L}`);
  if (!send) {
    console.log(` 회수할 것 ${pending}건${blocked ? `, 막힌 것 ${blocked}건` : ""}. 실제로 보내려면 SEND=1 을 붙일 것.`);
    console.log("");
    console.log(" 회수해도 되돌릴 수 있다 — admin 으로 grant-relayer-roles.js 를 다시 돌리면 된다.");
    console.log(" 봉인과 달리 영구적이지 않다.");
  } else if (pending === 0) {
    console.log(" 회수한 것 없음.");
  } else {
    console.log(` ${pending}건 회수 완료.`);
    console.log("");
    console.log(" 이 주소로는 위 기능을 더 이상 부를 수 없다. 남는 쪽으로 실제로 도는지");
    console.log(" 확인할 것 — 리스너를 통한 봉인·보상이 여전히 되는지 한 번 돌려본다.");
  }
  if (blocked) {
    console.log("");
    console.log(` ⚠ ${blocked}건은 건너뛰었다. 위 ✗ 사유를 볼 것.`);
  }
  console.log(`${L}\n`);
}

main().catch((e) => {
  console.error(`\n오류: ${e.shortMessage || e.message}\n`);
  process.exit(1);
});
