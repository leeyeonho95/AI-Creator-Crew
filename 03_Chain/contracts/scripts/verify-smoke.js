// 배포된 SmokeTest 의 상태와 이벤트를 온체인에서 다시 읽어 확인한다.
//   npx hardhat run scripts/verify-smoke.js --network sepolia
const fs = require("fs");
const path = require("path");
const { ethers, network } = require("hardhat");

async function main() {
  const file = path.join(__dirname, "..", "deployments", `${network.name}.json`);
  const info = JSON.parse(fs.readFileSync(file, "utf8"));
  const address = info.contracts.SmokeTest;

  const contract = await ethers.getContractAt("SmokeTest", address);
  const provider = ethers.provider;

  console.log("컨트랙트   :", address);
  console.log("코드 크기  :", ((await provider.getCode(address)).length - 2) / 2, "바이트");

  // 상태 조회
  console.log("\nused(1)    :", await contract.used(1), "  ← ping(1,42) 이 반영됐으면 true");
  console.log("used(999)  :", await contract.used(999), "  ← 호출 안 한 id 는 false");
  console.log("today()    :", (await contract.today()).toString());

  // 이벤트 조회 (배포 블록부터만 — 공개 RPC 는 범위 제한이 있다)
  const deployBlock = (await provider.getTransactionReceipt(info.txHashes.deploy)).blockNumber;
  const logs = await contract.queryFilter(contract.filters.Pinged(), deployBlock, "latest");

  console.log("\nPinged 이벤트:", logs.length, "건 (배포 블록", deployBlock, "이후)");
  for (const log of logs) {
    console.log("  블록 %s | sender=%s id=%s value=%s at=%s",
      log.blockNumber, log.args[0], log.args[1].toString(), log.args[2].toString(), log.args[3].toString());
  }

  // 가드 동작 확인 (같은 id 재호출은 revert 해야 한다)
  console.log("\n가드 확인  : ping(1, ...) 재호출 시도 (revert 예상)");
  try {
    await contract.ping.staticCall(1, 99);
    console.log("  ❌ revert 하지 않았다 — 가드가 동작하지 않는다");
  } catch (e) {
    const decoded = contract.interface.parseError(e.data ?? "0x");
    console.log("  ✅ revert 됨:", decoded ? `${decoded.name}(${decoded.args[0]})` : e.shortMessage);
  }
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
