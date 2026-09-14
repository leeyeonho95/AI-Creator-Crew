// WorkRegistry 를 배포하고 등록 가드를 실제로 확인한다 (-157).
//   npx hardhat run scripts/deploy-work-registry.js --network ssafy
//
// 컨트랙트는 온체인에 올라가므로 CI 가 자동 배포하지 않는다(06_Infra/scripts/lib.sh:28).
// 배포하면 주소가 확정되고, 버그를 고치면 새 주소에 다시 배포해야 한다.
const fs = require("fs");
const path = require("path");
const { ethers, network } = require("hardhat");

// SSAFY 네트워크에는 블록 탐색기가 없다. 확인은 RPC 직접 조회로 한다.
const RPC_URL = process.env.CHAIN_RPC_URL || "https://rpc.ssafy-blockchain.com";

async function main() {
  const [deployer] = await ethers.getSigners();
  const provider = ethers.provider;
  const before = await provider.getBalance(deployer.address);

  console.log("네트워크    :", network.name);
  console.log("배포 지갑   :", deployer.address);
  console.log("배포 전 잔액:", ethers.formatEther(before), "ETH\n");

  // 데모 단계에서는 ADMIN·ORACLE 을 같은 릴레이어 계정에 둔다 (SeasonRegistry와 동일 관례).
  // 프로덕션 전환 시 역할별 키 분리를 권장한다.
  const admin = deployer.address;
  const oracle = deployer.address;

  console.log("생성자 인자");
  console.log("  admin  :", admin);
  console.log("  oracle :", oracle, "(데모 — 같은 계정)\n");

  console.log("배포 중...");
  const factory = await ethers.getContractFactory("WorkRegistry");
  const contract = await factory.deploy(admin, oracle);
  const deployTx = contract.deploymentTransaction();
  await contract.waitForDeployment();

  const address = await contract.getAddress();
  const receipt = await deployTx.wait();

  console.log("컨트랙트    :", address);
  console.log("배포 tx     :", deployTx.hash);
  console.log("가스 사용   :", receipt.gasUsed.toString());
  console.log("블록        :", receipt.blockNumber);

  // ── 배포 직후 확인 ────────────────────────────────────
  console.log("\n권한 확인");
  const ORACLE_ROLE = await contract.ORACLE_ROLE();
  const ADMIN_ROLE = await contract.ADMIN_ROLE();
  console.log("  ORACLE_ROLE :", await contract.hasRole(ORACLE_ROLE, oracle));
  console.log("  ADMIN_ROLE  :", await contract.hasRole(ADMIN_ROLE, admin));
  // 데모 배포는 admin == oracle(같은 릴레이어 계정)이라 이 둘이 항상 같은 주소의 권한을
  // 보여준다. "ADMIN이 register()를 직접 호출할 수 없다"는 보장은 admin/oracle을 별도
  // 주소로 배포했을 때만 의미가 있고, 그건 유닛테스트(workRegistry.test.js)로 이미 검증했다.

  console.log("\n미등록 조회 확인");
  const probeHash = ethers.keccak256(ethers.toUtf8Bytes("smoke-test-probe"));
  console.log("  isRegistered(임의 해시) :", await contract.isRegistered(probeHash));
  console.log("  workIdOf(임의 해시)     :", (await contract.workIdOf(probeHash)).toString(), "(0 이면 미등록)");
  console.log("  totalWorks()            :", (await contract.totalWorks()).toString());

  const after = await provider.getBalance(deployer.address);
  console.log("\n배포 후 잔액:", ethers.formatEther(after), "ETH");
  console.log("소모        :", ethers.formatEther(before - after), "ETH");

  // ── 산출물 기록 ───────────────────────────────────────
  const outPath = path.join(__dirname, "..", "deployments", `${network.name}.json`);
  let out = {};
  if (fs.existsSync(outPath)) out = JSON.parse(fs.readFileSync(outPath, "utf8"));

  out.network = network.name;
  out.chainId = Number((await provider.getNetwork()).chainId);
  out.deployedAt = new Date().toISOString();
  out.deployer = deployer.address;
  out.contracts = { ...(out.contracts || {}), WorkRegistry: address };
  out.txHashes = { ...(out.txHashes || {}), deployWorkRegistry: deployTx.hash };
  out.constructorArgs = {
    ...(out.constructorArgs || {}),
    WorkRegistry: { admin, oracle },
  };

  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, JSON.stringify(out, null, 2) + "\n");
  console.log("\n산출물 기록 :", outPath);

  // 탐색기가 없으므로 누구나 재현할 수 있는 조회 명령을 남긴다.
  console.log("\n확인 방법 (블록 탐색기 없음 — RPC 직접 조회)");
  console.log(`  curl -s -X POST ${RPC_URL} -H "Content-Type: application/json" \\`);
  console.log(`    -d '{"jsonrpc":"2.0","id":1,"method":"eth_getCode","params":["${address}","latest"]}'`);

  console.log("\n인프라에 전달할 값");
  console.log(`  CONTRACT_WORK_ADDRESS=${address}`);
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
