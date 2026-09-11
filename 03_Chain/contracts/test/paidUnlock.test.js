const { expect } = require("chai");
const { ethers } = require("hardhat");

describe("PaidUnlock — 프롬프트 열람권 구매 (구 -164, #156 하위 작업)", function () {
  let token, unlock, admin, rewardMinter, creator, buyer, other;
  const PRICE = ethers.parseUnits("80", 18); // 기술 스펙 예시가(프롬프트 열람 -80 T)

  beforeEach(async function () {
    [admin, rewardMinter, creator, buyer, other] = await ethers.getSigners();

    const tokenFactory = await ethers.getContractFactory("CrewToken");
    token = await tokenFactory.deploy(admin.address, rewardMinter.address, ethers.parseUnits("1000", 18));
    await token.waitForDeployment();

    const unlockFactory = await ethers.getContractFactory("PaidUnlock");
    unlock = await unlockFactory.deploy(admin.address, await token.getAddress());
    await unlock.waitForDeployment();

    // buyer에게 구매할 토큰을 보상 경로로 지급 (현금 구매 경로가 없으므로 이 방식으로만 잔액이 생긴다)
    await token.connect(rewardMinter).claimSessionReward(buyer.address, 1, 50); // 100 T
  });

  it("배포 시 token 주소가 고정되고, address(0)이면 InvalidToken으로 revert한다", async function () {
    expect(await unlock.token()).to.equal(await token.getAddress());

    const factory = await ethers.getContractFactory("PaidUnlock");
    await expect(factory.deploy(admin.address, ethers.ZeroAddress)).to.be.revertedWithCustomError(
      factory,
      "InvalidToken"
    );
  });

  describe("listPrompt", function () {
    it("등록하면 PromptListed 이벤트가 나고 creator/price가 저장된다", async function () {
      await expect(unlock.connect(creator).listPrompt(1, PRICE))
        .to.emit(unlock, "PromptListed")
        .withArgs(1, creator.address, PRICE);

      const listing = await unlock.prompts(1);
      expect(listing.creator).to.equal(creator.address);
      expect(listing.price).to.equal(PRICE);
    });

    it("같은 workId를 두 번 등록하면 AlreadyListed로 revert한다 (가격 변경 미지원, 13일 범위)", async function () {
      await unlock.connect(creator).listPrompt(1, PRICE);
      await expect(unlock.connect(creator).listPrompt(1, PRICE)).to.be.revertedWithCustomError(
        unlock,
        "AlreadyListed"
      );
    });

    it("price가 0이면 InvalidPrice로 revert한다", async function () {
      await expect(unlock.connect(creator).listPrompt(1, 0)).to.be.revertedWithCustomError(
        unlock,
        "InvalidPrice"
      );
    });
  });

  describe("purchase", function () {
    beforeEach(async function () {
      await unlock.connect(creator).listPrompt(1, PRICE);
    });

    it("approve 후 구매하면 전액 창작자에게 이전되고 hasAccess가 true가 된다", async function () {
      await token.connect(buyer).approve(await unlock.getAddress(), PRICE);

      await expect(unlock.connect(buyer).purchase(1))
        .to.emit(unlock, "PromptPurchased")
        .withArgs(1, buyer.address, creator.address, PRICE);

      expect(await unlock.hasAccess(1, buyer.address)).to.equal(true);
      expect(await token.balanceOf(creator.address)).to.equal(PRICE); // 전액 창작자 지급, 수수료 없음
      expect(await token.balanceOf(buyer.address)).to.equal(ethers.parseUnits("20", 18)); // 100 - 80
    });

    it("등록되지 않은 workId를 구매하면 NotListed로 revert한다", async function () {
      await token.connect(buyer).approve(await unlock.getAddress(), PRICE);
      await expect(unlock.connect(buyer).purchase(999)).to.be.revertedWithCustomError(unlock, "NotListed");
    });

    it("approve 없이 구매하면 표준 ERC-20 승인 부족 오류로 revert한다", async function () {
      await expect(unlock.connect(buyer).purchase(1)).to.be.reverted;
    });

    it("같은 buyer가 두 번 구매하면 AlreadyPurchased로 revert한다", async function () {
      await token.connect(buyer).approve(await unlock.getAddress(), PRICE * 2n);
      await unlock.connect(buyer).purchase(1);

      await expect(unlock.connect(buyer).purchase(1))
        .to.be.revertedWithCustomError(unlock, "AlreadyPurchased")
        .withArgs(1, buyer.address);
    });

    it("잔액이 부족하면 표준 ERC-20 오류로 revert하고 hasAccess는 되돌아간다 (트랜잭션 전체 revert)", async function () {
      // other는 토큰이 없다
      await token.connect(other).approve(await unlock.getAddress(), PRICE);
      await expect(unlock.connect(other).purchase(1)).to.be.reverted;
      expect(await unlock.hasAccess(1, other.address)).to.equal(false);
    });
  });
});
