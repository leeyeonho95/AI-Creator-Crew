const { expect } = require("chai");
const { ethers } = require("hardhat");

describe("CrewToken — 활동 보상 mint + 소비 (#156)", function () {
  let token, admin, rewardMinter, voter, player, other, creator;
  let ADMIN_ROLE, REWARD_MINTER_ROLE;

  const MAX_SUPPLY = ethers.parseUnits("1000", 18); // 테스트용으로 작게 잡는다 (immutable이라 가능)
  const DAILY_CAP = ethers.parseUnits("100", 18);
  const PAIR_RATE = ethers.parseUnits("2", 18);
  const AI_STUDIO_GENERATE = ethers.keccak256(ethers.toUtf8Bytes("AI_STUDIO_GENERATE"));
  const OTHER_REASON = ethers.keccak256(ethers.toUtf8Bytes("SOMETHING_ELSE"));

  beforeEach(async function () {
    [admin, rewardMinter, voter, player, other, creator] = await ethers.getSigners();

    const factory = await ethers.getContractFactory("CrewToken");
    token = await factory.deploy(admin.address, rewardMinter.address, MAX_SUPPLY);
    await token.waitForDeployment();

    ADMIN_ROLE = await token.ADMIN_ROLE();
    REWARD_MINTER_ROLE = await token.REWARD_MINTER_ROLE();
  });

  describe("배포", function () {
    it("admin/rewardMinter 롤이 올바르게 부여된다", async function () {
      expect(await token.hasRole(await token.DEFAULT_ADMIN_ROLE(), admin.address)).to.equal(true);
      expect(await token.hasRole(ADMIN_ROLE, admin.address)).to.equal(true);
      expect(await token.hasRole(REWARD_MINTER_ROLE, rewardMinter.address)).to.equal(true);
      expect(await token.hasRole(REWARD_MINTER_ROLE, admin.address)).to.equal(false);
    });

    it("name/symbol/decimals가 CrewToken/CREW/18이다", async function () {
      expect(await token.name()).to.equal("CrewToken");
      expect(await token.symbol()).to.equal("CREW");
      expect(await token.decimals()).to.equal(18);
    });

    it("admin 또는 rewardMinter가 address(0)이면 InvalidRole로 revert한다", async function () {
      const factory = await ethers.getContractFactory("CrewToken");
      await expect(
        factory.deploy(ethers.ZeroAddress, rewardMinter.address, MAX_SUPPLY)
      ).to.be.revertedWithCustomError(factory, "InvalidRole");
      await expect(
        factory.deploy(admin.address, ethers.ZeroAddress, MAX_SUPPLY)
      ).to.be.revertedWithCustomError(factory, "InvalidRole");
    });

    it("초기 totalSupply는 0이다 — 사전 발행 풀이 없다(TKN-08)", async function () {
      expect(await token.totalSupply()).to.equal(0);
    });
  });

  describe("claimSessionReward — 투표 세션 보상", function () {
    it("REWARD_MINTER_ROLE이 호출하면 pairCount * PAIR_REWARD_RATE 만큼 mint된다", async function () {
      const pairCount = 10; // 10쌍 = 20 T (기술 스펙 확정값)
      const expected = PAIR_RATE * BigInt(pairCount);

      await expect(token.connect(rewardMinter).claimSessionReward(voter.address, 1, pairCount))
        .to.emit(token, "RewardGranted")
        .withArgs(voter.address, 1, expected, ethers.keccak256(ethers.toUtf8Bytes("SESSION")));

      expect(await token.balanceOf(voter.address)).to.equal(expected);
      expect(expected).to.equal(ethers.parseUnits("20", 18));
    });

    it("REWARD_MINTER_ROLE이 아니면 revert한다 (AccessControl)", async function () {
      await expect(
        token.connect(other).claimSessionReward(voter.address, 1, 10)
      )
        .to.be.revertedWithCustomError(token, "AccessControlUnauthorizedAccount")
        .withArgs(other.address, REWARD_MINTER_ROLE);
    });

    it("같은 sessionId로 두 번 청구하면 AlreadyRewarded로 revert한다 (재생 방지)", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 42, 10);
      await expect(
        token.connect(rewardMinter).claimSessionReward(voter.address, 42, 10)
      )
        .to.be.revertedWithCustomError(token, "AlreadyRewarded")
        .withArgs(42);
    });

    it("pairCount가 0이면 InvalidAmount로 revert한다", async function () {
      await expect(
        token.connect(rewardMinter).claimSessionReward(voter.address, 1, 0)
      ).to.be.revertedWithCustomError(token, "InvalidAmount");
    });
  });

  describe("claimGameReward — 안목 게임 보상", function () {
    it("REWARD_MINTER_ROLE이 호출하면 amount만큼 mint되고 GAME 이벤트가 난다", async function () {
      const amount = ethers.parseUnits("15", 18);
      await expect(token.connect(rewardMinter).claimGameReward(player.address, 100, amount))
        .to.emit(token, "RewardGranted")
        .withArgs(player.address, 100, amount, ethers.keccak256(ethers.toUtf8Bytes("GAME")));

      expect(await token.balanceOf(player.address)).to.equal(amount);
    });

    it("같은 setId로 두 번 청구하면 AlreadyRewarded로 revert한다", async function () {
      const amount = ethers.parseUnits("15", 18);
      await token.connect(rewardMinter).claimGameReward(player.address, 7, amount);
      await expect(
        token.connect(rewardMinter).claimGameReward(player.address, 7, amount)
      )
        .to.be.revertedWithCustomError(token, "AlreadyRewarded")
        .withArgs(7);
    });
  });

  describe("일일 한도 — 투표와 게임이 합산된다 (GAM-06, 기술 스펙 v8)", function () {
    it("투표만으로 정확히 100 T(50쌍)까지는 성공한다", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 50); // 50쌍 = 100 T
      expect(await token.balanceOf(voter.address)).to.equal(DAILY_CAP);
    });

    it("하루 누적이 DAILY_REWARD_CAP을 넘는 순간 DailyCapExceeded로 revert한다", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 50); // 100 T 소진
      await expect(
        token.connect(rewardMinter).claimSessionReward(voter.address, 2, 1) // +2 T → 102 T
      ).to.be.revertedWithCustomError(token, "DailyCapExceeded");
    });

    it("투표(60 T) + 게임(25 T)을 섞어도 합계가 한도 안이면 둘 다 성공한다 (85 T)", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 30); // 60 T
      await token.connect(rewardMinter).claimGameReward(voter.address, 2, ethers.parseUnits("25", 18)); // +25 T = 85 T
      expect(await token.balanceOf(voter.address)).to.equal(ethers.parseUnits("85", 18));
    });

    it("투표(60 T) 이후 게임으로 45 T를 더 요청하면(합계 105 T) DailyCapExceeded로 revert한다", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 30); // 60 T
      await expect(
        token.connect(rewardMinter).claimGameReward(voter.address, 2, ethers.parseUnits("45", 18))
      ).to.be.revertedWithCustomError(token, "DailyCapExceeded");
    });

    it("다음 날에는 한도가 다시 리셋된다 (KST 자정 경계, today() 재사용)", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 50); // 100 T 소진
      await ethers.provider.send("evm_increaseTime", [24 * 60 * 60]);
      await ethers.provider.send("evm_mine");

      await expect(token.connect(rewardMinter).claimSessionReward(voter.address, 2, 10)).to.not.be.reverted;
    });

    it("서로 다른 주소는 한도를 공유하지 않는다", async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 50); // voter 100 T
      await expect(
        token.connect(rewardMinter).claimSessionReward(player.address, 2, 50) // player 별도 100 T
      ).to.not.be.reverted;
    });
  });

  describe("MAX_SUPPLY — 총량 상한 (결정 3, SSF 미사용 대신 채택한 안전장치)", function () {
    it("MAX_SUPPLY는 배포 시 넘긴 값이다 (immutable, 상한은 배포 후 불변)", async function () {
      expect(await token.MAX_SUPPLY()).to.equal(MAX_SUPPLY);
    });

    it("totalSupply가 MAX_SUPPLY를 넘기게 되는 지급은 SupplyCapExceeded로 revert한다", async function () {
      // MAX_SUPPLY = 1000 T. 하루 한도(100 T) 안에서 서로 다른 주소 10명에게 100 T씩 채워
      // 정확히 상한에 닿게 한 뒤, 11번째 지급이 상한을 넘기는지 확인한다.
      const signers = await ethers.getSigners();
      for (let i = 0; i < 10; i++) {
        await token.connect(rewardMinter).claimSessionReward(signers[i].address, 1000 + i, 50); // 100 T씩
      }
      expect(await token.totalSupply()).to.equal(MAX_SUPPLY);

      await expect(
        token.connect(rewardMinter).claimSessionReward(signers[10].address, 2000, 1) // +2 T
      ).to.be.revertedWithCustomError(token, "SupplyCapExceeded");
    });

    it("상한에 정확히 닿는 지급은 성공한다 (경계값)", async function () {
      const signers = await ethers.getSigners();
      for (let i = 0; i < 9; i++) {
        await token.connect(rewardMinter).claimSessionReward(signers[i].address, 3000 + i, 50); // 900 T
      }
      // 마지막 100 T를 채워 정확히 MAX_SUPPLY에 닿는다.
      await expect(
        token.connect(rewardMinter).claimSessionReward(signers[9].address, 3100, 50)
      ).to.not.be.reverted;
      expect(await token.totalSupply()).to.equal(MAX_SUPPLY);
    });
  });

  describe("claimAccruedReward — 지갑 연결 시 적립분 일괄 mint (-161 ★ 추가 요구사항)", function () {
    it("REWARD_MINTER_ROLE이 호출하면 amount만큼 mint되고 AccruedSettled 이벤트가 난다", async function () {
      const amount = ethers.parseUnits("120", 18); // 가입 100 T + 그 사이 쌓인 세션분 예시. 하루 한도(100 T)를 넘는 값.
      await expect(token.connect(rewardMinter).claimAccruedReward(voter.address, amount))
        .to.emit(token, "AccruedSettled")
        .withArgs(voter.address, amount);

      expect(await token.balanceOf(voter.address)).to.equal(amount);
    });

    it("DAILY_REWARD_CAP을 넘는 금액도 한 번에 정산된다 — 하루 한도가 적용되지 않는다", async function () {
      const overDailyCap = DAILY_CAP + ethers.parseUnits("50", 18); // 150 T > 100 T 일일 한도
      await expect(
        token.connect(rewardMinter).claimAccruedReward(voter.address, overDailyCap)
      ).to.not.be.reverted;
      expect(await token.balanceOf(voter.address)).to.equal(overDailyCap);
    });

    it("정산 후 같은 날 claimSessionReward를 호출해도 일일 한도는 별도로 그대로 적용된다", async function () {
      // 정산(적립분 catch-up)과 그날의 신규 지급 한도는 별개 회계다 — 정산이 크게 들어와도
      // 정산 이후의 "그날 새로 버는" 100 T 한도는 그대로 유지되어야 한다.
      await token.connect(rewardMinter).claimAccruedReward(voter.address, DAILY_CAP); // 100 T 정산
      await expect(token.connect(rewardMinter).claimSessionReward(voter.address, 1, 50)).to.not.be.reverted; // +100 T 신규
      expect(await token.balanceOf(voter.address)).to.equal(DAILY_CAP * 2n);
    });

    it("같은 주소로 두 번째 호출하면 AlreadySettled로 revert한다 (멱등 보장)", async function () {
      const amount = ethers.parseUnits("100", 18);
      await token.connect(rewardMinter).claimAccruedReward(voter.address, amount);
      await expect(
        token.connect(rewardMinter).claimAccruedReward(voter.address, ethers.parseUnits("1", 18))
      )
        .to.be.revertedWithCustomError(token, "AlreadySettled")
        .withArgs(voter.address);
    });

    it("amount가 0이면 InvalidAmount로 revert한다", async function () {
      await expect(
        token.connect(rewardMinter).claimAccruedReward(voter.address, 0)
      ).to.be.revertedWithCustomError(token, "InvalidAmount");
    });

    it("REWARD_MINTER_ROLE이 아니면 revert한다 (AccessControl)", async function () {
      await expect(
        token.connect(other).claimAccruedReward(voter.address, ethers.parseUnits("10", 18))
      )
        .to.be.revertedWithCustomError(token, "AccessControlUnauthorizedAccount")
        .withArgs(other.address, REWARD_MINTER_ROLE);
    });

    it("MAX_SUPPLY를 넘기는 정산은 SupplyCapExceeded로 revert한다 — 총량 상한은 그대로 적용된다", async function () {
      const overSupply = MAX_SUPPLY + 1n;
      await expect(
        token.connect(rewardMinter).claimAccruedReward(voter.address, overSupply)
      ).to.be.revertedWithCustomError(token, "SupplyCapExceeded");
    });

    it("서로 다른 주소는 각자 1회씩 정산할 수 있다", async function () {
      const amount = ethers.parseUnits("100", 18);
      await token.connect(rewardMinter).claimAccruedReward(voter.address, amount);
      await expect(token.connect(rewardMinter).claimAccruedReward(player.address, amount)).to.not.be.reverted;
    });

    it("MAX_ACCRUED_SETTLE(10,000 T)을 넘는 amount는 AccruedTooLarge로 revert한다 (코드 리뷰 반영)", async function () {
      const tooLarge = ethers.parseUnits("10001", 18);
      await expect(
        token.connect(rewardMinter).claimAccruedReward(voter.address, tooLarge)
      )
        .to.be.revertedWithCustomError(token, "AccruedTooLarge")
        .withArgs(tooLarge);
    });

    it("MAX_ACCRUED_SETTLE 값 자체는 컨트랙트 상수로 10,000 T다", async function () {
      expect(await token.MAX_ACCRUED_SETTLE()).to.equal(ethers.parseUnits("10000", 18));
    });

    it("정확히 MAX_ACCRUED_SETTLE 만큼은 성공한다 (경계값, 총량 상한이 넉넉한 배포에서)", async function () {
      // 이 describe의 공용 token은 테스트용으로 MAX_SUPPLY를 1000 T로 작게 잡아뒀다(위 참고) —
      // 10,000 T 정산 자체를 경계값으로 확인하려면 총량 상한이 그보다 넉넉한 별도 배포가 필요하다.
      const factory = await ethers.getContractFactory("CrewToken");
      const bigSupplyToken = await factory.deploy(
        admin.address,
        rewardMinter.address,
        ethers.parseUnits("20000", 18)
      );
      await bigSupplyToken.waitForDeployment();

      const atCap = ethers.parseUnits("10000", 18);
      await expect(bigSupplyToken.connect(rewardMinter).claimAccruedReward(voter.address, atCap)).to.not.be
        .reverted;
      expect(await bigSupplyToken.balanceOf(voter.address)).to.equal(atCap);
    });
  });

  describe("spend — 스튜디오 생성 소비 (소각)", function () {
    beforeEach(async function () {
      await token.connect(rewardMinter).claimSessionReward(voter.address, 1, 50); // 100 T 보유
    });

    it("AI_STUDIO_GENERATE reason으로 호출하면 소각되고 Spent 이벤트가 난다", async function () {
      const amount = ethers.parseUnits("30", 18);
      await expect(token.connect(voter).spend(amount, AI_STUDIO_GENERATE))
        .to.emit(token, "Spent")
        .withArgs(voter.address, amount, AI_STUDIO_GENERATE);

      expect(await token.balanceOf(voter.address)).to.equal(ethers.parseUnits("70", 18));
      expect(await token.totalSupply()).to.equal(ethers.parseUnits("70", 18)); // 소각되어 총량도 줄어든다
    });

    it("다른 reason이면 InvalidSpendReason으로 revert한다", async function () {
      await expect(
        token.connect(voter).spend(ethers.parseUnits("10", 18), OTHER_REASON)
      )
        .to.be.revertedWithCustomError(token, "InvalidSpendReason")
        .withArgs(OTHER_REASON);
    });

    it("amount가 0이면 InvalidAmount로 revert한다", async function () {
      await expect(
        token.connect(voter).spend(0, AI_STUDIO_GENERATE)
      ).to.be.revertedWithCustomError(token, "InvalidAmount");
    });

    it("잔액보다 많이 쓰려 하면 표준 ERC-20 부족 잔액 오류로 revert한다", async function () {
      const tooMuch = ethers.parseUnits("101", 18);
      await expect(token.connect(voter).spend(tooMuch, AI_STUDIO_GENERATE)).to.be.reverted;
    });
  });

  describe("현금 구매 차단 (TKN-08)", function () {
    it("판매/온램프 함수가 없다 — 누구나 부를 수 있는 공개 mint 진입점이 없다", function () {
      expect(token.interface.getFunction("mint")).to.equal(null);
      expect(token.interface.getFunction("buy")).to.equal(null);
    });
  });

  describe("today() — KST 기준 일자", function () {
    it("SeasonRegistry의 today()와 같은 계산식이다 (기술 스펙 §2-7 v7 수정 ③)", async function () {
      const before = await token.today();
      await ethers.provider.send("evm_increaseTime", [24 * 60 * 60]);
      await ethers.provider.send("evm_mine");
      const after = await token.today();
      expect(after - before).to.equal(1n);
    });
  });
});
