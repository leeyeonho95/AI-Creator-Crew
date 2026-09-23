// SSAFY 네트워크 연결과 배포 지갑 상태를 확인한다.
//   로컬  : npm run check:local
//   SSAFY: npm run check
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
  console.log("잔액          :", eth, "ETH");

  if (network.name === "ssafy") {
    const gasPrice = (await provider.getFeeData()).gasPrice ?? 0n;
    console.log("gasPrice      :", gasPrice.toString());

    if (gasPrice === 0n) {
      // 이 체인은 가스가 무료다. 잔액 0 이어도 배포·전송이 된다(2026-09-10 실측).
      // faucet 이 필요 없고 계정 화이트리스트도 없어서, 사용자가 아무 준비 없이 쓸 수 있다.
      console.log("\n배포 준비 완료. gasPrice 가 0 이라 잔액이 없어도 트랜잭션이 나간다.");
    } else if (balance === 0n) {
      console.log("\ngasPrice 가 0 이 아닌데 잔액이 0 이다. 배포 전에 확인이 필요하다.");
    } else {
      console.log("\n배포 준비 완료.");
    }
  }
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
