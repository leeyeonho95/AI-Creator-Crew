// 배포에 쓰일 지갑 주소만 확인한다. 개인키는 출력하지 않는다.
async function main() {
  const [deployer] = await ethers.getSigners();
  console.log("배포 지갑 주소:", deployer.address);
}
main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
