const { expect } = require("chai");
const { anyValue } = require("@nomicfoundation/hardhat-chai-matchers/withArgs");
const { ethers } = require("hardhat");

describe("WorkRegistry — 작품 지문 (#157)", function () {
  let contract, admin, oracle, other, creator;
  let ADMIN_ROLE, ORACLE_ROLE;

  const Origin = { Generated: 0, Uploaded: 1 };

  const styleId = 3;
  const contentHash = ethers.keccak256(ethers.toUtf8Bytes("content-bytes"));
  const metadataHash = ethers.keccak256(ethers.toUtf8Bytes("prompt+model+params"));
  const metadataURI = "s3://bucket/works/1/meta.json";

  beforeEach(async function () {
    [admin, oracle, other, creator] = await ethers.getSigners();

    const factory = await ethers.getContractFactory("WorkRegistry");
    contract = await factory.deploy(admin.address, oracle.address);
    await contract.waitForDeployment();

    ADMIN_ROLE = await contract.ADMIN_ROLE();
    ORACLE_ROLE = await contract.ORACLE_ROLE();
  });

  it("배포 시 admin/oracle 롤이 올바르게 부여된다", async function () {
    expect(await contract.hasRole(await contract.DEFAULT_ADMIN_ROLE(), admin.address)).to.equal(true);
    expect(await contract.hasRole(ADMIN_ROLE, admin.address)).to.equal(true);
    expect(await contract.hasRole(ORACLE_ROLE, oracle.address)).to.equal(true);
    expect(await contract.hasRole(ORACLE_ROLE, admin.address)).to.equal(false);
  });

  it("oracle을 address(0)로 배포하면 InvalidOracle로 revert한다", async function () {
    const factory = await ethers.getContractFactory("WorkRegistry");
    await expect(factory.deploy(admin.address, ethers.ZeroAddress)).to.be.revertedWithCustomError(
      factory,
      "InvalidOracle"
    );
  });

  it("ORACLE_ROLE이 작품을 등록하면 WorkRegistered 이벤트가 발생하고 workId 1부터 채번된다", async function () {
    await expect(
      contract
        .connect(oracle)
        .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI)
    )
      .to.emit(contract, "WorkRegistered")
      .withArgs(1, styleId, creator.address, contentHash, metadataHash, Origin.Generated, metadataURI, anyValue);

    const work = await contract.getWork(1);
    expect(work.styleId).to.equal(styleId);
    expect(work.contentHash).to.equal(contentHash);
    expect(work.metadataHash).to.equal(metadataHash);
    expect(work.origin).to.equal(Origin.Generated);
    expect(work.creatorAddress).to.equal(creator.address);
    expect(work.metadataURI).to.equal(metadataURI);
    expect(work.timestamp).to.not.equal(0);

    expect(await contract.totalWorks()).to.equal(1);
    expect(await contract.isRegistered(contentHash)).to.equal(true);
    expect(await contract.workIdOf(contentHash)).to.equal(1);
  });

  it("workId는 등록할 때마다 1씩 증가한다", async function () {
    const hash2 = ethers.keccak256(ethers.toUtf8Bytes("second-content"));

    await contract
      .connect(oracle)
      .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI);
    await contract
      .connect(oracle)
      .register(styleId, hash2, metadataHash, Origin.Uploaded, creator.address, metadataURI);

    expect(await contract.workIdOf(contentHash)).to.equal(1);
    expect(await contract.workIdOf(hash2)).to.equal(2);
    expect(await contract.totalWorks()).to.equal(2);
  });

  it("ORACLE_ROLE이 아니면 revert한다 (사용자가 직접 호출할 수 없다)", async function () {
    await expect(
      contract
        .connect(other)
        .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI)
    )
      .to.be.revertedWithCustomError(contract, "AccessControlUnauthorizedAccount")
      .withArgs(other.address, ORACLE_ROLE);
  });

  it("ADMIN_ROLE도 register()를 직접 호출할 수 없다 (권한자도 우회 불가)", async function () {
    await expect(
      contract
        .connect(admin)
        .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI)
    )
      .to.be.revertedWithCustomError(contract, "AccessControlUnauthorizedAccount")
      .withArgs(admin.address, ORACLE_ROLE);
  });

  it("동일 contentHash를 재등록하면 DuplicateContent로 revert한다 (WRK-03)", async function () {
    await contract
      .connect(oracle)
      .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI);

    await expect(
      contract
        .connect(oracle)
        .register(styleId, contentHash, metadataHash, Origin.Uploaded, other.address, "s3://other")
    )
      .to.be.revertedWithCustomError(contract, "DuplicateContent")
      .withArgs(contentHash, 1);
  });

  it("ADMIN_ROLE이 ORACLE_ROLE을 자기에게 부여해도 중복 등록은 여전히 막힌다", async function () {
    await contract
      .connect(oracle)
      .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI);

    await contract.connect(admin).grantRole(ORACLE_ROLE, admin.address);
    expect(await contract.hasRole(ORACLE_ROLE, admin.address)).to.equal(true);

    await expect(
      contract
        .connect(admin)
        .register(styleId, contentHash, metadataHash, Origin.Generated, creator.address, metadataURI)
    )
      .to.be.revertedWithCustomError(contract, "DuplicateContent")
      .withArgs(contentHash, 1);
  });

  it("빈 contentHash는 등록할 수 없다", async function () {
    await expect(
      contract
        .connect(oracle)
        .register(styleId, ethers.ZeroHash, metadataHash, Origin.Generated, creator.address, metadataURI)
    ).to.be.revertedWithCustomError(contract, "EmptyContentHash");
  });

  it("빈 metadataHash는 등록할 수 없다 (프롬프트 무결성 근거)", async function () {
    await expect(
      contract
        .connect(oracle)
        .register(styleId, contentHash, ethers.ZeroHash, Origin.Generated, creator.address, metadataURI)
    ).to.be.revertedWithCustomError(contract, "EmptyMetadataHash");
  });

  it("창작자 주소가 0이면 등록할 수 없다", async function () {
    await expect(
      contract
        .connect(oracle)
        .register(styleId, contentHash, metadataHash, Origin.Generated, ethers.ZeroAddress, metadataURI)
    ).to.be.revertedWithCustomError(contract, "InvalidCreatorAddress");
  });

  it("미등록 contentHash는 workIdOf가 0, isRegistered가 false를 반환한다", async function () {
    expect(await contract.workIdOf(contentHash)).to.equal(0);
    expect(await contract.isRegistered(contentHash)).to.equal(false);
  });

  it("미등록 workId 조회는 timestamp == 0인 빈 구조체를 반환한다", async function () {
    const work = await contract.getWork(999);
    expect(work.timestamp).to.equal(0);
    expect(work.creatorAddress).to.equal(ethers.ZeroAddress);
  });

  it("origin 값(generated/uploaded)이 그대로 저장·조회된다", async function () {
    const hash2 = ethers.keccak256(ethers.toUtf8Bytes("uploaded-content"));
    await contract
      .connect(oracle)
      .register(styleId, hash2, metadataHash, Origin.Uploaded, creator.address, metadataURI);

    const work = await contract.getWork(1);
    expect(work.origin).to.equal(Origin.Uploaded);
  });

  it("서로 다른 styleId끼리는 영향을 주지 않는다", async function () {
    const hashA = ethers.keccak256(ethers.toUtf8Bytes("style-a"));
    const hashB = ethers.keccak256(ethers.toUtf8Bytes("style-b"));

    await contract.connect(oracle).register(1, hashA, metadataHash, Origin.Generated, creator.address, metadataURI);
    await contract.connect(oracle).register(2, hashB, metadataHash, Origin.Generated, creator.address, metadataURI);

    const workA = await contract.getWork(1);
    const workB = await contract.getWork(2);
    expect(workA.styleId).to.equal(1);
    expect(workB.styleId).to.equal(2);
  });
});
