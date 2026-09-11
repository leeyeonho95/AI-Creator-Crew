// MentoringEscrow 배포 (S15P21A302-207). deploy-crewtoken.js 와 같은 패턴을 따른다.
//   npx hardhat run scripts/deploy-mentoring-escrow.js --network ssafy
//
// 전제
//   - ⚠ CrewToken 이 먼저 배포돼 있어야 한다. 생성자에 토큰 주소를 넘긴다(immutable).
//     deployments/ssafy.json 의 contracts.CrewToken 을 읽는다. 없으면 스크립트가 멈춘다.
//     CONTRACT_TOKEN_ADDRESS 환경변수로 덮어쓸 수 있다.
//   - admin / oracle 기본값은 배포자(DEPLOYER_PRIVATE_KEY) 본인 계정이다.
//     Node 릴레이어를 따로 쓰면 .env 에 ORACLE_ADDRESS 를 넣는다.
//   - 토큰 주소는 배포 후 바꿀 수 없다. 잘못 넣으면 재배포뿐이므로 배포 직후 대조한다.
const fs = require("fs");
const path = require("path");
const { ethers, network } = require("hardhat");

async function main() {
  const [deployer] = await ethers.getSigners();
  const provider = ethers.provider;
  const before = await provider.getBalance(deployer.address);

  const file = path.join(__dirname, "..", "deployments", `${network.name}.json`);
  const existing = fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, "utf8")) : {};

  const tokenAddress = process.env.CONTRACT_TOKEN_ADDRESS || existing.contracts?.CrewToken;
  if (!tokenAddress || tokenAddress === ethers.ZeroAddress) {
    throw new Error(
      `CrewToken 주소를 찾을 수 없다. 먼저 deploy-crewtoken.js 를 돌리거나 ` +
        `CONTRACT_TOKEN_ADDRESS 를 지정할 것 (읽은 파일: ${path.relative(process.cwd(), file)})`
    );
  }

  const adminAddress = process.env.ADMIN_ADDRESS || deployer.address;
  const oracleAddress = process.env.ORACLE_ADDRESS || deployer.address;

  console.log("네트워크      :", network.name);
  console.log("배포 지갑     :", deployer.address);
  console.log("배포 전 잔액  :", ethers.formatEther(before), "ETH\n");

  console.log("생성자 인자");
  console.log("  admin       :", adminAddress);
  console.log("  oracle      :", oracleAddress, oracleAddress === deployer.address ? "(데모 — 배포자와 같은 계정)" : "");
  console.log("  token       :", tokenAddress, "\n");

  // 토큰 주소가 진짜 ERC-20 인지 먼저 확인한다. 오타나 0 주소를 넣고 배포하면
  // immutable 이라 되돌릴 방법이 없다.
  //
  // 코드가 없는 주소면 ethers 가 BAD_DATA 디코드 오류를 던지는데, 그 메시지만
  // 보고는 원인을 알 수 없다. 여기서 먼저 걸러 읽을 수 있는 문장으로 바꾼다.
  const code = await provider.getCode(tokenAddress);
  if (code === "0x") {
    throw new Error(
      `${tokenAddress} 에 컨트랙트가 없다. 주소 오타이거나, 다른 네트워크에 배포된 주소이거나, ` +
        `deployments/${network.name}.json 이 오래된 것이다. CrewToken 을 먼저 배포할 것`
    );
  }

  const token = await ethers.getContractAt("CrewToken", tokenAddress);
  let symbol;
  try {
    symbol = await token.symbol();
  } catch {
    throw new Error(`${tokenAddress} 가 ERC-20 이 아니다 (symbol() 호출 실패). 주소를 확인할 것`);
  }
  console.log("토큰 확인");
  console.log("  symbol      :", symbol);
  console.log("  totalSupply :", ethers.formatUnits(await token.totalSupply(), 18), "\n");

  console.log("배포 중...");
  const factory = await ethers.getContractFactory("MentoringEscrow");
  const escrow = await factory.deploy(adminAddress, oracleAddress, tokenAddress);
  const deployTx = escrow.deploymentTransaction();
  await escrow.waitForDeployment();

  const address = await escrow.getAddress();
  const receipt = await deployTx.wait();

  console.log("컨트랙트      :", address);
  console.log("배포 tx       :", deployTx.hash);
  console.log("가스 사용     :", receipt.gasUsed.toString());
  console.log("블록          :", receipt.blockNumber);

  // ── 배포 직후 확인 ────────────────────────────────────
  console.log("\n권한 확인");
  const ADMIN_ROLE = await escrow.ADMIN_ROLE();
  const ORACLE_ROLE = await escrow.ORACLE_ROLE();
  console.log("  ADMIN_ROLE  :", await escrow.hasRole(ADMIN_ROLE, adminAddress));
  console.log("  ORACLE_ROLE :", await escrow.hasRole(ORACLE_ROLE, oracleAddress));

  console.log("\n고정값 확인");
  const linked = await escrow.token();
  console.log("  token       :", linked);
  console.log("  일치        :", linked.toLowerCase() === tokenAddress.toLowerCase());
  console.log("  DEADLINE    :", (await escrow.DEADLINE()).toString(), "초 (72시간 =", 72 * 3600, ")");
  console.log("  가격 범위    :", ethers.formatUnits(await escrow.MIN_PRICE(), 18), "~", ethers.formatUnits(await escrow.MAX_PRICE(), 18), "T");
  console.log("  일일 상한 범위:", (await escrow.MIN_DAILY_CAP()).toString(), "~", (await escrow.MAX_DAILY_CAP()).toString());
  console.log("  nextRequestId:", (await escrow.nextRequestId()).toString(), "(1 이어야 한다)");
  console.log("  today()     :", (await escrow.today()).toString(), "(KST 에폭 일수)");

  // immutable 이라 되돌릴 수 없다. 확인만 하지 않고 여기서 멈춘다.
  if (linked.toLowerCase() !== tokenAddress.toLowerCase()) {
    throw new Error(`토큰 주소가 어긋났다: 기대 ${tokenAddress}, 실제 ${linked}`);
  }
  if ((await escrow.DEADLINE()) !== BigInt(72 * 3600)) {
    throw new Error("DEADLINE 이 72시간이 아니다");
  }

  const after = await provider.getBalance(deployer.address);
  console.log("\n배포 후 잔액  :", ethers.formatEther(after), "ETH");
  console.log("소모          :", ethers.formatEther(before - after), "ETH");

  // ── 산출물 기록 ───────────────────────────────────────
  const out = {
    ...existing,
    network: network.name,
    chainId: Number((await provider.getNetwork()).chainId),
    deployedAt: new Date().toISOString(),
    deployer: deployer.address,
    contracts: {
      ...(existing.contracts || {}),
      MentoringEscrow: address,
    },
    txHashes: {
      ...(existing.txHashes || {}),
      mentoringEscrowDeploy: deployTx.hash,
    },
    constructorArgs: {
      ...(existing.constructorArgs || {}),
      MentoringEscrow: [adminAddress, oracleAddress, tokenAddress],
    },
  };
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, JSON.stringify(out, null, 2) + "\n");
  console.log("\n산출물 기록   :", path.relative(process.cwd(), file));

  // 탐색기가 없으므로 누구나 재현할 수 있는 조회 명령을 남긴다.
  const rpc = process.env.CHAIN_RPC_URL || "https://rpc.ssafy-blockchain.com";
  console.log("\n확인 방법 (블록 탐색기 없음 — RPC 직접 조회)");
  console.log(`  curl -s -X POST ${rpc} -H "Content-Type: application/json" \\`);
  console.log(`    -d '{"jsonrpc":"2.0","id":1,"method":"eth_getCode","params":["${address}","latest"]}'`);

  console.log("\n다음 단계");
  console.log(`  06_Infra/.env 에 CONTRACT_ESCROW_ADDRESS=${address}`);
  console.log("  멘티는 요청 전에 CrewToken.approve(escrow, price) 를 먼저 호출해야 한다 (팝업 2회)");
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
