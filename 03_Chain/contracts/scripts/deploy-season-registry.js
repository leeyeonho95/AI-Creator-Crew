// SeasonRegistry 를 배포하고 봉인 가드를 실제로 확인한다 (-159).
//   npx hardhat run scripts/deploy-season-registry.js --network ssafy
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

  // 데모 단계에서는 ADMIN·SEALER 를 같은 릴레이어 계정에 둔다 (기능명세서 0장).
  // 프로덕션 전환 시 역할별 키 분리를 권장한다.
  const admin = deployer.address;
  const sealer = deployer.address;

  console.log("생성자 인자");
  console.log("  admin  :", admin);
  console.log("  sealer :", sealer, "(데모 — 같은 계정)\n");

  console.log("배포 중...");
  const factory = await ethers.getContractFactory("SeasonRegistry");
  const contract = await factory.deploy(admin, sealer);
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
  const SEALER_ROLE = await contract.SEALER_ROLE();
  const ADMIN_ROLE = await contract.ADMIN_ROLE();
  console.log("  SEALER_ROLE :", await contract.hasRole(SEALER_ROLE, sealer));
  console.log("  ADMIN_ROLE  :", await contract.hasRole(ADMIN_ROLE, admin));

  console.log("\n키 유도 확인 (도메인 분리자)");
  const seasonKey = await contract.seasonKeyOf(2, 7);
  const offchain = ethers.keccak256(
    ethers.solidityPacked(["string", "uint8", "uint32"], ["SEASON", 2, 7])
  );
  console.log("  온체인  seasonKeyOf(2, 7) :", seasonKey);
  console.log("  오프체인 재현             :", offchain);
  console.log("  일치                     :", seasonKey === offchain);

  const today = await contract.today();
  console.log("\ntoday() (KST 에폭 일수)   :", today.toString());

  console.log("\n미봉인 시즌 조회");
  const empty = await contract.getSeason(2, 7);
  console.log("  sealedAt :", empty.sealedAt.toString(), "(0 이면 미봉인)");
  console.log("  isSealed :", await contract.isSealed(2, 7));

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
  out.contracts = { ...(out.contracts || {}), SeasonRegistry: address };
  out.txHashes = { ...(out.txHashes || {}), deploySeasonRegistry: deployTx.hash };
  out.constructorArgs = {
    ...(out.constructorArgs || {}),
    SeasonRegistry: { admin, sealer },
  };

  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, JSON.stringify(out, null, 2) + "\n");
  console.log("\n산출물 기록 :", outPath);

  // 탐색기가 없으므로 누구나 재현할 수 있는 조회 명령을 남긴다.
  console.log("\n확인 방법 (블록 탐색기 없음 — RPC 직접 조회)");
  console.log(`  curl -s -X POST ${RPC_URL} -H "Content-Type: application/json" \\`);
  console.log(`    -d '{"jsonrpc":"2.0","id":1,"method":"eth_getCode","params":["${address}","latest"]}'`);

  console.log("\n인프라에 전달할 값");
  console.log(`  CONTRACT_SEASON_ADDRESS=${address}`);
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
