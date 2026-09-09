const { expect } = require("chai");
const { anyValue } = require("@nomicfoundation/hardhat-chai-matchers/withArgs");
const { ethers } = require("hardhat");

describe("SeasonRegistry — 시즌 봉인 (#159)", function () {
  let contract, admin, sealer, other;
  let ADMIN_ROLE, SEALER_ROLE;

  const styleId = 2;
  const seasonNo = 7;
  const startsAt = 1767225600;
  const endsAt = 1769817600;
  const matchCount = 48204;
  const workCount = 248;
  const datasetRoot = ethers.keccak256(ethers.toUtf8Bytes("dataset-root"));
  const eloParamsHash = ethers.keccak256(ethers.toUtf8Bytes("elo-params"));
  const rankingHash = ethers.keccak256(ethers.toUtf8Bytes("ranking"));
  const voterAuditRoot = ethers.ZeroHash;

  beforeEach(async function () {
    [admin, sealer, other] = await ethers.getSigners();

    const factory = await ethers.getContractFactory("SeasonRegistry");
    contract = await factory.deploy(admin.address, sealer.address);
    await contract.waitForDeployment();

    ADMIN_ROLE = await contract.ADMIN_ROLE();
    SEALER_ROLE = await contract.SEALER_ROLE();
  });

  it("배포 시 admin/sealer 롤이 올바르게 부여된다", async function () {
    expect(await contract.hasRole(await contract.DEFAULT_ADMIN_ROLE(), admin.address)).to.equal(true);
    expect(await contract.hasRole(ADMIN_ROLE, admin.address)).to.equal(true);
    expect(await contract.hasRole(SEALER_ROLE, sealer.address)).to.equal(true);
    expect(await contract.hasRole(SEALER_ROLE, admin.address)).to.equal(false);
  });

  it("seasonKeyOf는 keccak256(styleId, seasonNo)와 같다 (기술 스펙 2-1)", async function () {
    const expected = ethers.keccak256(
      ethers.solidityPacked(["uint8", "uint32"], [styleId, seasonNo])
    );
    expect(await contract.seasonKeyOf(styleId, seasonNo)).to.equal(expected);
  });

  it("SEALER_ROLE이 시즌을 봉인하면 SeasonSealed 이벤트가 발생하고 값이 저장된다", async function () {
    const key = await contract.seasonKeyOf(styleId, seasonNo);

    await expect(
      contract
        .connect(sealer)
        .sealSeason(
          styleId,
          seasonNo,
          startsAt,
          endsAt,
          matchCount,
          workCount,
          datasetRoot,
          eloParamsHash,
          rankingHash,
          voterAuditRoot
        )
    )
      .to.emit(contract, "SeasonSealed")
      .withArgs(key, styleId, seasonNo, datasetRoot, eloParamsHash, rankingHash, anyValue);

    const season = await contract.getSeason(styleId, seasonNo);
    expect(season.styleId).to.equal(styleId);
    expect(season.seasonNo).to.equal(seasonNo);
    expect(season.startsAt).to.equal(startsAt);
    expect(season.endsAt).to.equal(endsAt);
    expect(season.matchCount).to.equal(matchCount);
    expect(season.workCount).to.equal(workCount);
    expect(season.datasetRoot).to.equal(datasetRoot);
    expect(season.eloParamsHash).to.equal(eloParamsHash);
    expect(season.rankingHash).to.equal(rankingHash);
    expect(season.sealedAt).to.not.equal(0);

    expect(await contract.isSealed(styleId, seasonNo)).to.equal(true);
  });

  it("SEALER_ROLE이 아니면 revert한다 (AccessControl)", async function () {
    await expect(
      contract
        .connect(other)
        .sealSeason(
          styleId,
          seasonNo,
          startsAt,
          endsAt,
          matchCount,
          workCount,
          datasetRoot,
          eloParamsHash,
          rankingHash,
          voterAuditRoot
        )
    )
      .to.be.revertedWithCustomError(contract, "AccessControlUnauthorizedAccount")
      .withArgs(other.address, SEALER_ROLE);
  });

  it("같은 (styleId, seasonNo)를 두 번 봉인하면 AlreadySealed로 revert한다 — ADMIN_ROLE을 포함해 누구도 우회할 수 없다", async function () {
    await contract
      .connect(sealer)
      .sealSeason(
        styleId,
        seasonNo,
        startsAt,
        endsAt,
        matchCount,
        workCount,
        datasetRoot,
        eloParamsHash,
        rankingHash,
        voterAuditRoot
      );

    const key = await contract.seasonKeyOf(styleId, seasonNo);

    await expect(
      contract
        .connect(sealer)
        .sealSeason(
          styleId,
          seasonNo,
          startsAt,
          endsAt,
          matchCount,
          workCount,
          datasetRoot,
          eloParamsHash,
          rankingHash,
          voterAuditRoot
        )
    )
      .to.be.revertedWithCustomError(contract, "AlreadySealed")
      .withArgs(key);
  });

  it("봉인되지 않은 시즌 조회는 sealedAt == 0인 빈 값을 반환한다", async function () {
    const season = await contract.getSeason(99, 1);
    expect(season.sealedAt).to.equal(0);
    expect(await contract.isSealed(99, 1)).to.equal(false);
  });

  it("일 단위 체크포인트를 봉인하고 재봉인은 막는다 (§9 결정 대기 #1)", async function () {
    const dayDate = 20260908;
    const dailyRoot = ethers.keccak256(ethers.toUtf8Bytes("daily-root"));

    await expect(contract.connect(sealer).sealDailyCheckpoint(styleId, dayDate, dailyRoot))
      .to.emit(contract, "DailyCheckpointSealed")
      .withArgs(styleId, dayDate, dailyRoot, anyValue);

    expect(await contract.dailyCheckpointOf(styleId, dayDate)).to.equal(dailyRoot);

    await expect(contract.connect(sealer).sealDailyCheckpoint(styleId, dayDate, dailyRoot))
      .to.be.revertedWithCustomError(contract, "AlreadyCheckpointed")
      .withArgs(styleId, dayDate);
  });

  it("today()는 KST 기준 일자를 반환한다 (스펙 2-7·6-4 _today()와 동일 계산)", async function () {
    const before = await contract.today();
    await ethers.provider.send("evm_increaseTime", [24 * 60 * 60]);
    await ethers.provider.send("evm_mine");
    const after = await contract.today();
    expect(after - before).to.equal(1n);
  });
});
