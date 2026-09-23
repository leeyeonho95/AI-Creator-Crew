const { expect } = require("chai");
const { anyUint } = require("@nomicfoundation/hardhat-chai-matchers/withArgs");
const { ethers, network } = require("hardhat");

describe("SmokeTest — 환경 구축 검증", function () {
  let contract;

  beforeEach(async function () {
    const factory = await ethers.getContractFactory("SmokeTest");
    contract = await factory.deploy();
    await contract.waitForDeployment();
  });

  it("배포되고 주소가 생긴다", async function () {
    expect(await contract.getAddress()).to.properAddress;
  });

  it("이벤트가 발생한다 (listener 가 구독할 대상)", async function () {
    const [signer] = await ethers.getSigners();
    await expect(contract.ping(1, 100))
      .to.emit(contract, "Pinged")
      .withArgs(signer.address, 1, 100, anyUint);
  });

  it("같은 id 로 두 번 호출하면 revert 한다 (스펙 2-9 상태 가드)", async function () {
    await contract.ping(7, 1);
    await expect(contract.ping(7, 1))
      .to.be.revertedWithCustomError(contract, "IdAlreadyUsed")
      .withArgs(7);
  });

  it("시간을 앞으로 돌릴 수 있다 (에스크로 72시간 자동 반환 테스트의 전제)", async function () {
    const before = await contract.today();

    // 72시간 점프. 실제로 72시간 기다릴 수는 없으므로 로컬 체인에서만 가능하다.
    await network.provider.send("evm_increaseTime", [72 * 60 * 60]);
    await network.provider.send("evm_mine");

    const after = await contract.today();
    expect(after - before).to.equal(3);
  });
});
