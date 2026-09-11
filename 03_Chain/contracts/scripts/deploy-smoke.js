// SmokeTest 를 배포하고 쓰기 트랜잭션까지 한 번 보내본다.
// 목적은 컴파일 → 배포 → 호출 → 이벤트 → 산출물 기록 경로가 뚫려 있는지 확인하는 것이다.
//   npx hardhat run scripts/deploy-smoke.js --network ssafy
const fs = require("fs");
const path = require("path");
const { ethers, network } = require("hardhat");

// SSAFY 네트워크에는 블록 탐색기가 없다.
const RPC_URL = process.env.CHAIN_RPC_URL || "https://rpc.ssafy-blockchain.com";

async function main() {
  const [deployer] = await ethers.getSigners();
  const provider = ethers.provider;
  const before = await provider.getBalance(deployer.address);

  console.log("네트워크   :", network.name);
  console.log("배포 지갑  :", deployer.address);
  console.log("배포 전 잔액:", ethers.formatEther(before), "ETH\n");

  // ── 배포 ──────────────────────────────────────────────
  console.log("배포 중...");
  const factory = await ethers.getContractFactory("SmokeTest");
  const contract = await factory.deploy();
  const deployTx = contract.deploymentTransaction();
  await contract.waitForDeployment();

  const address = await contract.getAddress();
  const deployReceipt = await deployTx.wait();

  console.log("컨트랙트   :", address);
  console.log("배포 tx    :", deployTx.hash);
  console.log("가스 사용  :", deployReceipt.gasUsed.toString());

  // ── 쓰기 트랜잭션 (이벤트 확인) ───────────────────────
  console.log("\nping() 호출 중...");
  const pingTx = await contract.ping(1, 42);
  const pingReceipt = await pingTx.wait();

  const parsed = pingReceipt.logs
    .map((log) => {
      try {
        return contract.interface.parseLog(log);
      } catch {
        return null;
      }
    })
    .find((e) => e && e.name === "Pinged");

  console.log("ping tx    :", pingTx.hash);
  console.log("가스 사용  :", pingReceipt.gasUsed.toString());
  if (parsed) {
    console.log("이벤트     : Pinged(sender=%s, id=%s, value=%s, at=%s)",
      parsed.args[0], parsed.args[1].toString(), parsed.args[2].toString(), parsed.args[3].toString());
  }

  console.log("today()    :", (await contract.today()).toString(), "(KST 기준 일자)");

  // ── 잔액 변화 ─────────────────────────────────────────
  const after = await provider.getBalance(deployer.address);
  console.log("\n배포 후 잔액:", ethers.formatEther(after), "ETH");
  console.log("소모        :", ethers.formatEther(before - after), "ETH");

  // ── 산출물 기록 (-153 하위작업: 배포 산출물 공유) ─────
  const out = {
    network: network.name,
    chainId: Number((await provider.getNetwork()).chainId),
    deployedAt: new Date().toISOString(),
    deployer: deployer.address,
    contracts: { SmokeTest: address },
    txHashes: { deploy: deployTx.hash, ping: pingTx.hash },
  };
  const file = path.join(__dirname, "..", "deployments", `${network.name}.json`);
  fs.writeFileSync(file, JSON.stringify(out, null, 2) + "\n");
  console.log("산출물 기록 :", path.relative(process.cwd(), file));

  // 탐색기가 없으므로 누구나 재현할 수 있는 조회 명령을 남긴다.
  console.log("\n확인 방법 (블록 탐색기 없음 — RPC 직접 조회)");
  console.log(`  curl -s -X POST ${RPC_URL} -H "Content-Type: application/json" \\`);
  console.log(`    -d '{"jsonrpc":"2.0","id":1,"method":"eth_getCode","params":["${address}","latest"]}'`);
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
