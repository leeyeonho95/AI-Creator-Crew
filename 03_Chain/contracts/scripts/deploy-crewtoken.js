// CrewToken + PaidUnlock 배포 (S15P21A302-156). deploy-smoke.js와 같은 패턴을 따른다.
//   npx hardhat run scripts/deploy-crewtoken.js --network ssafy
//
// 전제 (2026-09-10 확정, v11_검토_및_다음결정사항.md / 에픽 S15P21A302-167):
//   - MAX_SUPPLY = 10_000_000e18 (CrewToken.sol의 immutable 파라미터로 넘긴다)
//   - admin / rewardMinter 기본값은 배포자(DEPLOYER_PRIVATE_KEY) 본인 계정이다.
//     실제 운영에서 Node 릴레이어 계정을 따로 쓸 경우, .env에 REWARD_MINTER_ADDRESS를
//     넣으면 그 주소로 REWARD_MINTER_ROLE을 부여한다 (관리자 권한은 여전히 배포자가 가진다).
//   - ⚠ 이 스크립트를 돌리기 전에 hardhat.config.js에 ssafy 네트워크(chainId 31221,
//     rpc https://rpc.ssafy-blockchain.com, gasPrice 0)가 있는지 먼저 확인할 것.
//     dev 브랜치에는 아직 없다 — feat/BE/Chain_Migration 브랜치(이연호, 커밋 9aba9da)에만
//     있고 dev에 머지되지 않았다(가상용님 확인, 2026-09-11). 그 브랜치로 전환하거나
//     dev 머지를 기다린 뒤 돌릴 것.
//   - ⚠ 배포 후 MAX_SUPPLY 값이 의도한 값과 다르면 스크립트가 실패한다(immutable이라
//     재배포 외엔 되돌릴 방법이 없어서 확인만 하지 않고 assert로 막는다).
const fs = require("fs");
const path = require("path");
const { ethers, network } = require("hardhat");

const MAX_SUPPLY = ethers.parseUnits("10000000", 18); // 결정 3 문서 그대로, 10_000_000e18

async function main() {
  const [deployer] = await ethers.getSigners();
  const provider = ethers.provider;
  const before = await provider.getBalance(deployer.address);

  const adminAddress = process.env.ADMIN_ADDRESS || deployer.address;
  const rewardMinterAddress = process.env.REWARD_MINTER_ADDRESS || deployer.address;

  console.log("네트워크      :", network.name);
  console.log("배포 지갑     :", deployer.address);
  console.log("배포 전 잔액  :", ethers.formatEther(before), "(gasPrice=0 네트워크면 0이어도 배포된다)");
  console.log("admin         :", adminAddress);
  console.log("rewardMinter  :", rewardMinterAddress);
  console.log("MAX_SUPPLY    :", ethers.formatUnits(MAX_SUPPLY, 18), "CREW\n");

  // ── 1. CrewToken 배포 ──────────────────────────────────
  console.log("CrewToken 배포 중...");
  const CrewToken = await ethers.getContractFactory("CrewToken");
  const crewToken = await CrewToken.deploy(adminAddress, rewardMinterAddress, MAX_SUPPLY);
  const crewTokenTx = crewToken.deploymentTransaction();
  await crewToken.waitForDeployment();
  const crewTokenAddress = await crewToken.getAddress();
  const crewTokenReceipt = await crewTokenTx.wait();

  console.log("CrewToken     :", crewTokenAddress);
  console.log("배포 tx       :", crewTokenTx.hash);
  console.log("가스 사용     :", crewTokenReceipt.gasUsed.toString(), "\n");

  // ── 2. PaidUnlock 배포 (CrewToken 주소를 넘긴다) ────────
  console.log("PaidUnlock 배포 중...");
  const PaidUnlock = await ethers.getContractFactory("PaidUnlock");
  const paidUnlock = await PaidUnlock.deploy(adminAddress, crewTokenAddress);
  const paidUnlockTx = paidUnlock.deploymentTransaction();
  await paidUnlock.waitForDeployment();
  const paidUnlockAddress = await paidUnlock.getAddress();
  const paidUnlockReceipt = await paidUnlockTx.wait();

  console.log("PaidUnlock    :", paidUnlockAddress);
  console.log("배포 tx       :", paidUnlockTx.hash);
  console.log("가스 사용     :", paidUnlockReceipt.gasUsed.toString(), "\n");

  // ── 3. 배포 후 확인 — MAX_SUPPLY가 immutable(생성자 인자)이라 여기서 잘못
  //      넘기면 영구히 굳는다. 그래서 확인만 하지 않고 안 맞으면 스크립트를 실패시킨다
  //      (가상용님 코드리뷰 반영, 2026-09-11).
  const onchainMaxSupply = await crewToken.MAX_SUPPLY();
  const onchainToken = await paidUnlock.token();

  console.log("검증 — CrewToken.MAX_SUPPLY() :", ethers.formatUnits(onchainMaxSupply, 18), "CREW");
  console.log("검증 — PaidUnlock.token()     :", onchainToken, onchainToken === crewTokenAddress ? "(일치)" : "(⚠ 불일치)");

  if (onchainMaxSupply !== MAX_SUPPLY) {
    throw new Error(
      `배포 인자 사고 — 온체인 MAX_SUPPLY(${onchainMaxSupply})가 의도한 값(${MAX_SUPPLY})과 다릅니다. ` +
        `immutable이라 이 컨트랙트에서는 되돌릴 수 없습니다. 재배포가 필요합니다.`,
    );
  }
  if (onchainToken !== crewTokenAddress) {
    throw new Error(
      `배포 인자 사고 — PaidUnlock.token()이 방금 배포한 CrewToken 주소와 다릅니다. 재배포가 필요합니다.`,
    );
  }

  // ── 4. 산출물 기록 — deployments/{network}.json에 병합 ─
  const file = path.join(__dirname, "..", "deployments", `${network.name}.json`);
  let existing = {};
  if (fs.existsSync(file)) {
    try {
      existing = JSON.parse(fs.readFileSync(file, "utf8"));
    } catch {
      existing = {};
    }
  }
  const out = {
    ...existing,
    network: network.name,
    chainId: Number((await provider.getNetwork()).chainId),
    deployedAt: new Date().toISOString(),
    deployer: deployer.address,
    contracts: {
      ...(existing.contracts || {}),
      CrewToken: crewTokenAddress,
      PaidUnlock: paidUnlockAddress,
    },
    txHashes: {
      ...(existing.txHashes || {}),
      crewTokenDeploy: crewTokenTx.hash,
      paidUnlockDeploy: paidUnlockTx.hash,
    },
    roles: {
      admin: adminAddress,
      rewardMinter: rewardMinterAddress,
    },
    constructorArgs: {
      CrewToken: [adminAddress, rewardMinterAddress, MAX_SUPPLY.toString()],
      PaidUnlock: [adminAddress, crewTokenAddress],
    },
  };
  fs.writeFileSync(file, JSON.stringify(out, null, 2) + "\n");
  console.log("\n산출물 기록   :", path.relative(process.cwd(), file));
  console.log("\n다음 단계: 06_Infra/.env 에 CONTRACT_TOKEN_ADDRESS=" + crewTokenAddress + " 로 옮겨 적기 (.env.example 안내 참고)");
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
