// Sepolia 연결과 배포 지갑 상태를 확인한다.
//   로컬  : npm run check:local
//   Sepolia: npm run check
const { ethers, network } = require("hardhat");

async function main() {
  const provider = ethers.provider;
  const net = await provider.getNetwork();

  console.log("네트워크      :", network.name);
  console.log("chainId       :", net.chainId.toString());
  console.log("최신 블록     :", await provider.getBlockNumber());

  const signers = await ethers.getSigners();
  if (signers.length === 0) {
    console.log("\n배포 지갑이 없다. .env 의 DEPLOYER_PRIVATE_KEY 를 채워야 한다.");
    return;
  }

  const deployer = signers[0];
  const balance = await provider.getBalance(deployer.address);
  const eth = ethers.formatEther(balance);

  console.log("배포 지갑     :", deployer.address);
  console.log("잔액          :", eth, network.name === "sepolia" ? "SepoliaETH" : "ETH");

  if (balance === 0n && network.name === "sepolia") {
    console.log("\n잔액이 0 이다. faucet 에서 위 주소로 테스트 ETH 를 받아야 배포할 수 있다.");
    console.log("  https://sepolia-faucet.pk910.de              (계정·잔액 조건 없음)");
    console.log("  https://cloud.google.com/application/web3/faucet/ethereum/sepolia");
  } else if (network.name === "sepolia") {
    console.log("\n배포 준비 완료.");
  }
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
