// 토큰 순환 시나리오. 로컬 hardhat 네트워크에서만 돈다 (실제 체인에 아무 영향 없음).
//
//   npx hardhat run scripts/scenario-token-cycle.js
//
// 유닛 테스트(test/crewToken.test.js)는 기능을 하나씩 본다. 이 스크립트는 그것들이
// **이어졌을 때** 실제로 순환하는지를 본다 — 벌고, 쓰고, 한도에 걸리고, 날이 바뀌면
// 풀리고, 이미 받은 건 다시 못 받는 흐름 전체.
//
// 실제 싸피 체인에서 돌리지 말 것. rewardedSessions·accruedSettled 는 영구 기록이라
// 한 번 쓴 id 와 주소는 되돌릴 수 없다.

const { ethers } = require("hardhat");

const T = (n) => ethers.parseEther(String(n));
const fmt = (wei) => `${ethers.formatEther(wei)} T`;

let step = 0;
function say(title) {
  step += 1;
  console.log(`\n[${step}] ${title}`);
}
function check(label, actual, expected) {
  const ok = actual === expected;
  console.log(`      ${ok ? "✅" : "❌"} ${label}: ${fmt(actual)}${ok ? "" : ` (기대 ${fmt(expected)})`}`);
  if (!ok) throw new Error(`${label} 불일치`);
}
async function mustRevert(label, promise, errorName) {
  try {
    await promise;
  } catch (e) {
    const hit = errorName ? (e.message || "").includes(errorName) : true;
    console.log(`      ${hit ? "✅" : "❌"} ${label} → revert${hit ? ` (${errorName})` : ` (다른 에러: ${e.message.slice(0, 80)})`}`);
    if (!hit) throw e;
    return;
  }
  throw new Error(`${label}: revert 해야 하는데 통과했다`);
}

/** KST 자정을 넘겨 다음 날로 보낸다. 컨트랙트의 _today() 와 같은 계산이다. */
async function advanceToNextKstDay() {
  const now = BigInt((await ethers.provider.getBlock("latest")).timestamp);
  const KST = now + 9n * 3600n;
  const nextMidnightKst = (KST / 86400n + 1n) * 86400n;
  await ethers.provider.send("evm_setNextBlockTimestamp", [Number(nextMidnightKst - 9n * 3600n + 60n)]);
  await ethers.provider.send("evm_mine", []);
}

async function main() {
  const [admin, relayer, voter] = await ethers.getSigners();

  console.log("═".repeat(64));
  console.log(" 토큰 순환 시나리오 (로컬 hardhat)");
  console.log("═".repeat(64));

  const token = await (await ethers.getContractFactory("CrewToken"))
    .deploy(admin.address, relayer.address, T(10_000_000));
  await token.waitForDeployment();

  const asRelayer = token.connect(relayer);
  const asVoter = token.connect(voter);
  const balance = () => token.balanceOf(voter.address);

  console.log(`\n배포 완료 · MAX_SUPPLY ${fmt(await token.MAX_SUPPLY())}`);
  console.log(`일일 한도 ${fmt(await token.DAILY_REWARD_CAP())} · 쌍당 ${fmt(await token.PAIR_REWARD_RATE())}`);

  // ── 벌기 ────────────────────────────────────────────────────
  say("가입 보상 40 T (주소당 1회)");
  await asRelayer.claimAccruedReward(voter.address, T(40));
  check("잔액", await balance(), T(40));

  say("투표 세션 10쌍 완주 → 쌍당 2 T = 20 T");
  await asRelayer.claimSessionReward(voter.address, 1001, 10);
  check("잔액", await balance(), T(60));

  say("안목 게임 세트 1회 → 15 T");
  await asRelayer.claimGameReward(voter.address, 2001, T(15));
  check("잔액", await balance(), T(75));
  console.log(`      오늘 누적 지급 ${fmt(await token.dailyRewarded(voter.address, await token.today()))}`);

  // ── 방어선 ──────────────────────────────────────────────────
  say("같은 sessionId 로 재지급 시도");
  await mustRevert("sessionId 1001 재사용", asRelayer.claimSessionReward(voter.address, 1001, 10), "AlreadyRewarded");

  say("가입 보상 재수령 시도");
  await mustRevert("claimAccruedReward 2회차", asRelayer.claimAccruedReward(voter.address, T(40)), "AlreadySettled");

  say("일일 한도(100 T) 초과 시도 — 오늘 35 T 썼으니 65 T 남았는데 66 T 요청");
  await mustRevert("33쌍 = 66 T", asRelayer.claimSessionReward(voter.address, 1002, 33), "DailyCapExceeded");
  console.log("      (가입 보상 40 T 은 한도에 안 잡힌다 — _claimReward 를 안 거치고");
  console.log("       _grantCapped 로 바로 간다. 하루치가 아니라 1회성이라서)");

  say("한도 안에서 채우기 — 32쌍 = 64 T");
  await asRelayer.claimSessionReward(voter.address, 1003, 32);
  check("잔액", await balance(), T(139));
  console.log(`      오늘 누적 ${fmt(await token.dailyRewarded(voter.address, await token.today()))} / 100 T`);

  say("한도가 1 T 남은 상태에서 1쌍(2 T) 더");
  await mustRevert("1쌍 = 2 T", asRelayer.claimSessionReward(voter.address, 1004, 1), "DailyCapExceeded");

  // ── 쓰기 ────────────────────────────────────────────────────
  const supplyBefore = await token.totalSupply();
  say("스튜디오 이미지 생성에 60 T 소비 (유저가 직접 호출 · 소각)");
  await asVoter.spend(T(60), await token.AI_STUDIO_GENERATE());
  check("잔액", await balance(), T(79));
  check("총 발행량", await token.totalSupply(), supplyBefore - T(60));
  console.log("      → 이전된 게 아니라 사라졌다. 플랫폼이 원가를 쓰는 단방향 소비다");

  say("정해진 reason 이 아닌 소비 시도");
  await mustRevert("임의 reason", asVoter.spend(T(1), ethers.id("AI_MENTORING")), "InvalidSpendReason");

  say("잔액보다 많이 쓰기");
  await mustRevert("79 T 보유 · 100 T 소비", asVoter.spend(T(100), await token.AI_STUDIO_GENERATE()), "ERC20InsufficientBalance");

  // ── 날이 바뀌면 ─────────────────────────────────────────────
  say("KST 자정을 넘긴다");
  const before = await token.today();
  await advanceToNextKstDay();
  console.log(`      day ${before} → ${await token.today()}`);

  say("한도가 풀렸는지 — 다시 10쌍");
  await asRelayer.claimSessionReward(voter.address, 1005, 10);
  check("잔액", await balance(), T(99));
  console.log("      ✅ 순환 성립: 벌기 → 쓰기 → 다시 벌기");

  console.log("\n" + "═".repeat(64));
  console.log(` 전 단계 통과 · 최종 잔액 ${fmt(await balance())} · 총 발행량 ${fmt(await token.totalSupply())}`);
  console.log("═".repeat(64) + "\n");
}

main().catch((e) => {
  console.error("\n❌ 시나리오 실패:", e.message);
  process.exitCode = 1;
});
