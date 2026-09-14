const { expect } = require("chai");
const { ethers } = require("hardhat");

describe("MentoringEscrow — 멘토링 예치·지급·반환 (#207)", function () {
  let token, escrow, admin, oracle, mentor, mentee, other;
  let ADMIN_ROLE, ORACLE_ROLE;

  const STYLE = 3;
  const PRICE = ethers.parseUnits("120", 18);
  const DAILY_CAP = 3;
  const MAX_SUPPLY = ethers.parseUnits("100000", 18);
  const DAY = 24 * 60 * 60;

  // 멘티에게 토큰을 넣어주는 경로는 보상 mint 뿐이다(현금 구매 불가).
  async function fund(to, amount, id) {
    await token.connect(oracle).claimAccruedReward(to.address, amount);
  }

  beforeEach(async function () {
    [admin, oracle, mentor, mentee, other] = await ethers.getSigners();

    const tokenFactory = await ethers.getContractFactory("CrewToken");
    token = await tokenFactory.deploy(admin.address, oracle.address, MAX_SUPPLY);
    await token.waitForDeployment();

    const escrowFactory = await ethers.getContractFactory("MentoringEscrow");
    escrow = await escrowFactory.deploy(admin.address, oracle.address, await token.getAddress());
    await escrow.waitForDeployment();

    ADMIN_ROLE = await escrow.ADMIN_ROLE();
    ORACLE_ROLE = await escrow.ORACLE_ROLE();

    await escrow.connect(mentor).setConfig(STYLE, PRICE, DAILY_CAP, true);
    await fund(mentee, ethers.parseUnits("1000", 18));
    await token.connect(mentee).approve(await escrow.getAddress(), ethers.MaxUint256);
  });

  describe("배포", function () {
    it("롤이 올바르게 부여된다", async function () {
      expect(await escrow.hasRole(await escrow.DEFAULT_ADMIN_ROLE(), admin.address)).to.equal(true);
      expect(await escrow.hasRole(ADMIN_ROLE, admin.address)).to.equal(true);
      expect(await escrow.hasRole(ORACLE_ROLE, oracle.address)).to.equal(true);
      expect(await escrow.hasRole(ORACLE_ROLE, admin.address)).to.equal(false);
    });

    it("token 주소와 DEADLINE 이 고정된다", async function () {
      expect(await escrow.token()).to.equal(await token.getAddress());
      expect(await escrow.DEADLINE()).to.equal(72 * 60 * 60);
    });

    it("요청 id 는 1부터 시작한다 — 0 은 미사용 표시로 남긴다", async function () {
      expect(await escrow.nextRequestId()).to.equal(1);
    });
  });

  describe("setConfig — 멘토 설정", function () {
    it("본인 설정만 바꾼다 — 남의 설정은 건드릴 수 없다", async function () {
      await escrow.connect(other).setConfig(STYLE, PRICE, 1, true);
      const mine = await escrow.configs(mentor.address, STYLE);
      expect(mine.dailyCap).to.equal(DAILY_CAP, "다른 주소 호출이 멘토 설정을 덮었다");
    });

    it("스타일마다 따로 설정된다", async function () {
      expect((await escrow.configs(mentor.address, 9)).active).to.equal(false);
      expect((await escrow.configs(mentor.address, STYLE)).active).to.equal(true);
    });

    it("가격 범위를 벗어나면 거부한다", async function () {
      await expect(escrow.connect(mentor).setConfig(STYLE, 0, DAILY_CAP, true))
        .to.be.revertedWithCustomError(escrow, "InvalidPrice");
      await expect(escrow.connect(mentor).setConfig(STYLE, ethers.parseUnits("1001", 18), DAILY_CAP, true))
        .to.be.revertedWithCustomError(escrow, "InvalidPrice");
    });

    it("일일 상한 범위(1~10)를 벗어나면 거부한다", async function () {
      await expect(escrow.connect(mentor).setConfig(STYLE, PRICE, 0, true))
        .to.be.revertedWithCustomError(escrow, "InvalidDailyCap");
      await expect(escrow.connect(mentor).setConfig(STYLE, PRICE, 11, true))
        .to.be.revertedWithCustomError(escrow, "InvalidDailyCap");
    });

    it("ConfigSet 이벤트를 낸다", async function () {
      await expect(escrow.connect(mentor).setConfig(STYLE, PRICE, 5, true))
        .to.emit(escrow, "ConfigSet").withArgs(mentor.address, STYLE, PRICE, 5, true);
    });
  });

  describe("request — 예치", function () {
    it("토큰이 컨트랙트로 잠기고 id 가 발급된다", async function () {
      const before = await token.balanceOf(mentee.address);
      await expect(escrow.connect(mentee).request(mentor.address, STYLE))
        .to.emit(escrow, "Requested");

      expect(await token.balanceOf(mentee.address)).to.equal(before - PRICE);
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(PRICE);

      const r = await escrow.getRequest(1);
      expect(r.mentee).to.equal(mentee.address);
      expect(r.mentor).to.equal(mentor.address);
      expect(r.amount).to.equal(PRICE);
      expect(r.status).to.equal(1); // Requested
    });

    it("id 가 1씩 증가한다 — 외부에서 받지 않으므로 충돌이 없다", async function () {
      await escrow.connect(mentee).request(mentor.address, STYLE);
      await escrow.connect(mentee).request(mentor.address, STYLE);
      expect(await escrow.nextRequestId()).to.equal(3);
      expect((await escrow.getRequest(1)).mentee).to.equal(mentee.address);
      expect((await escrow.getRequest(2)).mentee).to.equal(mentee.address);
    });

    it("deadline 이 72시간 뒤로 잡힌다", async function () {
      const tx = await escrow.connect(mentee).request(mentor.address, STYLE);
      const block = await ethers.provider.getBlock((await tx.wait()).blockNumber);
      expect((await escrow.getRequest(1)).deadline).to.equal(block.timestamp + 72 * 60 * 60);
    });

    it("비활동 멘토에게는 요청할 수 없다", async function () {
      await escrow.connect(mentor).setConfig(STYLE, PRICE, DAILY_CAP, false);
      await expect(escrow.connect(mentee).request(mentor.address, STYLE))
        .to.be.revertedWithCustomError(escrow, "MentorInactive");
    });

    it("설정이 없는 스타일에는 요청할 수 없다", async function () {
      await expect(escrow.connect(mentee).request(mentor.address, 99))
        .to.be.revertedWithCustomError(escrow, "MentorInactive");
    });

    it("자기 자신에게는 요청할 수 없다", async function () {
      await escrow.connect(mentee).setConfig(STYLE, PRICE, DAILY_CAP, true);
      await expect(escrow.connect(mentee).request(mentee.address, STYLE))
        .to.be.revertedWithCustomError(escrow, "SelfRequest");
    });

    it("일일 상한을 넘으면 거부한다", async function () {
      for (let i = 0; i < DAILY_CAP; i++) {
        await escrow.connect(mentee).request(mentor.address, STYLE);
      }
      await expect(escrow.connect(mentee).request(mentor.address, STYLE))
        .to.be.revertedWithCustomError(escrow, "MentorDailyCap");
    });

    it("다음 날이 되면 일일 상한이 리셋된다", async function () {
      for (let i = 0; i < DAILY_CAP; i++) {
        await escrow.connect(mentee).request(mentor.address, STYLE);
      }
      await ethers.provider.send("evm_increaseTime", [DAY]);
      await ethers.provider.send("evm_mine");
      await expect(escrow.connect(mentee).request(mentor.address, STYLE)).to.not.be.reverted;
    });

    it("일일 상한은 멘토별로 따로 센다", async function () {
      await escrow.connect(other).setConfig(STYLE, PRICE, DAILY_CAP, true);
      for (let i = 0; i < DAILY_CAP; i++) {
        await escrow.connect(mentee).request(mentor.address, STYLE);
      }
      await expect(escrow.connect(mentee).request(other.address, STYLE)).to.not.be.reverted;
    });

    it("approve 가 없으면 실패한다 — 멘티 본인이 승인해야 한다", async function () {
      await token.connect(mentee).approve(await escrow.getAddress(), 0);
      await expect(escrow.connect(mentee).request(mentor.address, STYLE))
        .to.be.revertedWithCustomError(token, "ERC20InsufficientAllowance");
    });

    it("잔액이 부족하면 실패한다", async function () {
      await escrow.connect(mentor).setConfig(STYLE, ethers.parseUnits("1000", 18), DAILY_CAP, true);
      await token.connect(mentee).transfer(other.address, await token.balanceOf(mentee.address));
      await expect(escrow.connect(mentee).request(mentor.address, STYLE))
        .to.be.revertedWithCustomError(token, "ERC20InsufficientBalance");
    });

    it("예치 후 멘토가 가격을 올려도 잠긴 금액은 그대로다", async function () {
      await escrow.connect(mentee).request(mentor.address, STYLE);
      await escrow.connect(mentor).setConfig(STYLE, ethers.parseUnits("500", 18), DAILY_CAP, true);
      expect((await escrow.getRequest(1)).amount).to.equal(PRICE);
    });
  });

  describe("release — 지급", function () {
    beforeEach(async function () {
      await escrow.connect(mentee).request(mentor.address, STYLE);
    });

    it("멘토에게 지급되고 상태가 Released 로 바뀐다", async function () {
      await expect(escrow.connect(oracle).release(1))
        .to.emit(escrow, "Released").withArgs(1, mentor.address, PRICE);
      expect(await token.balanceOf(mentor.address)).to.equal(PRICE);
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(0);
      expect((await escrow.getRequest(1)).status).to.equal(2);
    });

    it("ORACLE_ROLE 이 아니면 호출할 수 없다", async function () {
      await expect(escrow.connect(mentor).release(1))
        .to.be.revertedWithCustomError(escrow, "AccessControlUnauthorizedAccount");
      await expect(escrow.connect(admin).release(1))
        .to.be.revertedWithCustomError(escrow, "AccessControlUnauthorizedAccount");
    });

    it("★ 두 번 호출하면 두 번째가 막힌다 — 남의 예치금 절도 차단", async function () {
      // 다른 멘티의 예치금이 같은 주소에 함께 쌓여 있는 상황을 만든다.
      await fund(other, ethers.parseUnits("1000", 18));
      await token.connect(other).approve(await escrow.getAddress(), ethers.MaxUint256);
      await escrow.connect(other).request(mentor.address, STYLE);
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(PRICE * 2n);

      await escrow.connect(oracle).release(1);
      await expect(escrow.connect(oracle).release(1))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");

      // 2번 요청자의 환불 재원이 그대로 남아 있어야 한다.
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(PRICE);
      await escrow.connect(mentor).decline(2);
      expect((await escrow.getRequest(2)).status).to.equal(3);
    });

    it("없는 id 는 거부한다", async function () {
      await expect(escrow.connect(oracle).release(999))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");
    });

    it("이미 거절된 요청은 지급할 수 없다", async function () {
      await escrow.connect(mentor).decline(1);
      await expect(escrow.connect(oracle).release(1))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");
    });
  });

  describe("decline — 멘토 거절", function () {
    beforeEach(async function () {
      await escrow.connect(mentee).request(mentor.address, STYLE);
    });

    it("멘티에게 반환되고 Declined 이벤트를 낸다", async function () {
      const before = await token.balanceOf(mentee.address);
      await expect(escrow.connect(mentor).decline(1))
        .to.emit(escrow, "Declined").withArgs(1, mentee.address, PRICE);
      expect(await token.balanceOf(mentee.address)).to.equal(before + PRICE);
      expect((await escrow.getRequest(1)).status).to.equal(3);
    });

    it("★ 멘토가 아니면 거부한다 — 누구나 남의 요청을 취소하는 griefing 차단", async function () {
      await expect(escrow.connect(other).decline(1))
        .to.be.revertedWithCustomError(escrow, "NotMentor");
      await expect(escrow.connect(mentee).decline(1))
        .to.be.revertedWithCustomError(escrow, "NotMentor");
      await expect(escrow.connect(oracle).decline(1))
        .to.be.revertedWithCustomError(escrow, "NotMentor");
    });

    it("두 번 거절할 수 없다", async function () {
      await escrow.connect(mentor).decline(1);
      await expect(escrow.connect(mentor).decline(1))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");
    });

    it("지급된 요청은 거절할 수 없다", async function () {
      await escrow.connect(oracle).release(1);
      await expect(escrow.connect(mentor).decline(1))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");
    });
  });

  describe("refund — 72시간 경과", function () {
    beforeEach(async function () {
      await escrow.connect(mentee).request(mentor.address, STYLE);
    });

    it("72시간 전에는 거부한다", async function () {
      await expect(escrow.connect(mentee).refund(1))
        .to.be.revertedWithCustomError(escrow, "DeadlineNotExpired");

      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 - 60]);
      await ethers.provider.send("evm_mine");
      await expect(escrow.connect(mentee).refund(1))
        .to.be.revertedWithCustomError(escrow, "DeadlineNotExpired");
    });

    it("72시간이 지나면 멘티에게 반환된다", async function () {
      const before = await token.balanceOf(mentee.address);
      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 + 1]);
      await ethers.provider.send("evm_mine");

      await expect(escrow.connect(mentee).refund(1))
        .to.emit(escrow, "Refunded").withArgs(1, mentee.address, PRICE);
      expect(await token.balanceOf(mentee.address)).to.equal(before + PRICE);
      expect((await escrow.getRequest(1)).status).to.equal(4);
    });

    it("★ 누구나 호출할 수 있다 — 운영자가 안 눌러도 자금이 잠기지 않는다", async function () {
      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 + 1]);
      await ethers.provider.send("evm_mine");

      const before = await token.balanceOf(mentee.address);
      await escrow.connect(other).refund(1); // 제3자가 눌러도
      expect(await token.balanceOf(mentee.address)).to.equal(before + PRICE, "반환은 항상 멘티에게 간다");
    });

    it("이미 지급된 요청은 반환할 수 없다", async function () {
      await escrow.connect(oracle).release(1);
      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 + 1]);
      await ethers.provider.send("evm_mine");
      await expect(escrow.connect(other).refund(1))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");
    });

    it("두 번 반환할 수 없다", async function () {
      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 + 1]);
      await ethers.provider.send("evm_mine");
      await escrow.connect(mentee).refund(1);
      await expect(escrow.connect(mentee).refund(1))
        .to.be.revertedWithCustomError(escrow, "RequestNotPending");
    });
  });

  describe("Declined 와 Refunded 는 구분된다", function () {
    it("거절과 무응답이 다른 이벤트로 나온다 — 응답률은 무응답만 반영한다", async function () {
      await escrow.connect(mentee).request(mentor.address, STYLE);
      await escrow.connect(mentee).request(mentor.address, STYLE);

      await expect(escrow.connect(mentor).decline(1)).to.emit(escrow, "Declined");

      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 + 1]);
      await ethers.provider.send("evm_mine");
      await expect(escrow.connect(mentee).refund(2)).to.emit(escrow, "Refunded");

      const declined = await escrow.queryFilter(escrow.filters.Declined());
      const refunded = await escrow.queryFilter(escrow.filters.Refunded());
      expect(declined.length).to.equal(1);
      expect(refunded.length).to.equal(1);
    });
  });

  describe("canRequest — 프론트 보조", function () {
    it("비활동이면 false", async function () {
      await escrow.connect(mentor).setConfig(STYLE, PRICE, DAILY_CAP, false);
      expect(await escrow.canRequest(mentor.address, STYLE)).to.equal(false);
    });

    it("상한을 채우면 false, 다음 날 다시 true", async function () {
      expect(await escrow.canRequest(mentor.address, STYLE)).to.equal(true);
      for (let i = 0; i < DAILY_CAP; i++) {
        await escrow.connect(mentee).request(mentor.address, STYLE);
      }
      expect(await escrow.canRequest(mentor.address, STYLE)).to.equal(false);

      await ethers.provider.send("evm_increaseTime", [DAY]);
      await ethers.provider.send("evm_mine");
      expect(await escrow.canRequest(mentor.address, STYLE)).to.equal(true);
    });
  });

  describe("today — KST 경계", function () {
    it("CrewToken 과 같은 값을 반환한다", async function () {
      expect(await escrow.today()).to.equal(await token.today());
    });
  });

  describe("예치금 회계", function () {
    it("여러 요청이 섞여도 컨트랙트 잔고가 맞는다", async function () {
      await fund(other, ethers.parseUnits("1000", 18));
      await token.connect(other).approve(await escrow.getAddress(), ethers.MaxUint256);

      await escrow.connect(mentee).request(mentor.address, STYLE); // 1
      await escrow.connect(other).request(mentor.address, STYLE); // 2
      await escrow.connect(mentee).request(mentor.address, STYLE); // 3
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(PRICE * 3n);

      await escrow.connect(oracle).release(1);
      await escrow.connect(mentor).decline(2);
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(PRICE);

      await ethers.provider.send("evm_increaseTime", [72 * 60 * 60 + 1]);
      await ethers.provider.send("evm_mine");
      await escrow.connect(mentee).refund(3);
      expect(await token.balanceOf(await escrow.getAddress())).to.equal(0, "예치금이 남거나 모자라면 안 된다");
    });
  });
});
