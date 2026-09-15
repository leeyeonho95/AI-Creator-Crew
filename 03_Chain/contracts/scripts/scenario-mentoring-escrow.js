// 멘토링 에스크로 시나리오. 로컬 hardhat 네트워크에서만 돈다 (실제 체인에 아무 영향 없음).
//
//   npx hardhat run scripts/scenario-mentoring-escrow.js
//
// 유닛 테스트(test/mentoringEscrow.test.js)는 기능을 하나씩 본다. 이 스크립트는 돈이
// 실제로 **한 바퀴 도는지**를 본다 — 멘티 지갑에서 나가서, 에스크로에 묶였다가,
// 세 갈래(지급·거절·마감반환) 중 하나로 빠져나가는 흐름 전체.
//
// 이걸 따로 만든 이유는 /ops/mentoring/release 를 종단으로 확인할 방법이 없어서다.
// 예치(request)는 멘티가 MetaMask 로 직접 부르는 함수라 릴레이어가 만들 수 없고,
// 그래서 지급에 넣을 requestId 를 얻을 데가 없다. 여기서 그 id 가 어디서 나오는지를
// 코드로 보여둔다 — Requested 이벤트다.
//
// 실제 싸피 체인에서 돌리지 말 것. 에스크로 상태는 되돌릴 수 없다.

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
  const tail = ok ? "" : ` (기대 ${fmt(expected)})`;
  console.log(`      ${ok ? "✅" : "❌"} ${label}: ${fmt(actual)}${tail}`);
  if (!ok) throw new Error(`${label} 불일치`);
}
function checkNum(label, actual, expected) {
  const ok = String(actual) === String(expected);
  const tail = ok ? "" : ` (기대 ${expected})`;
  console.log(`      ${ok ? "✅" : "❌"} ${label}: ${actual}${tail}`);
  if (!ok) throw new Error(`${label} 불일치`);
}
async function mustRevert(label, promise, errorName) {
  try {
    await promise;
  } catch (e) {
    const hit = errorName ? (e.message || "").includes(errorName) : true;
    const tail = hit ? ` (${errorName})` : ` (다른 에러: ${e.message.slice(0, 80)})`;
    console.log(`      ${hit ? "✅" : "❌"} ${label} → revert${tail}`);
    if (!hit) throw e;
    return;
  }
  throw new Error(`${label}: revert 해야 하는데 통과했다`);
}

/** Requested 이벤트에서 컨트랙트가 발급한 id 를 꺼낸다. Spring 도 이 자리에서 얻어야 한다. */
async function requestAndGetId(escrowAsMentee, escrow, mentor, styleId) {
  const receipt = await (await escrowAsMentee.request(mentor, styleId)).wait();
  for (const log of receipt.logs) {
    try {
      const parsed = escrow.interface.parseLog(log);
      if (parsed && parsed.name === "Requested") return parsed.args.id;
    } catch {
      // 에스크로가 낸 로그가 아니다 (토큰 Transfer 등) — 넘어간다.
    }
  }
  throw new Error("Requested 이벤트를 못 찾았다");
}

/** 마감(72h) 이후로 시계를 민다. */
async function advancePastDeadline() {
  await ethers.provider.send("evm_increaseTime", [72 * 3600 + 60]);
  await ethers.provider.send("evm_mine", []);
}

async function main() {
  const [admin, oracle, mentor, mentee] = await ethers.getSigners();
  const STYLE = 3;
  const PRICE = T(50);

  console.log("═".repeat(64));
  console.log(" 멘토링 에스크로 시나리오 (로컬 hardhat)");
  console.log("═".repeat(64));

  const token = await (await ethers.getContractFactory("CrewToken"))
    .deploy(admin.address, oracle.address, T(10_000_000));
  await token.waitForDeployment();

  const escrow = await (await ethers.getContractFactory("MentoringEscrow"))
    .deploy(admin.address, oracle.address, await token.getAddress());
  await escrow.waitForDeployment();

  const escrowAddr = await escrow.getAddress();
  const asMentor = escrow.connect(mentor);
  const asMentee = escrow.connect(mentee);
  const asOracle = escrow.connect(oracle);

  say("멘티에게 토큰을 쥐여준다 (활동 보상 경로)");
  await token.connect(oracle).claimAccruedReward(mentee.address, T(500));
  check("멘티 잔고", await token.balanceOf(mentee.address), T(500));

  say("멘토가 스타일별 가격·일일 상한을 직접 설정한다");
  // 가격이 온체인에 있어야 컨트랙트가 예치 금액을 스스로 검증한다. 오프체인이면
  // 릴레이를 우회한 직접 호출로 아무 금액이나 넣을 수 있다(스펙 2-3 정정 4).
  await asMentor.setConfig(STYLE, PRICE, 2, true);
  console.log(`      가격 ${fmt(PRICE)} · 일일 상한 2건 · 활성`);
  checkNum("지금 요청 가능한가", await escrow.canRequest(mentor.address, STYLE), "true");

  say("멘티가 예치한다 — 승인 없이는 못 한다");
  await mustRevert("approve 전 request", asMentee.request(mentor.address, STYLE), "ERC20InsufficientAllowance");
  await token.connect(mentee).approve(escrowAddr, PRICE * 3n);

  const id1 = await requestAndGetId(asMentee, escrow, mentor.address, STYLE);
  console.log(`      ★ 컨트랙트가 발급한 requestId = ${id1}  ← Spring 이 여기서 받아 저장해야 한다`);
  check("멘티 잔고 (예치만큼 빠짐)", await token.balanceOf(mentee.address), T(450));
  check("에스크로 잔고 (묶여 있음)", await token.balanceOf(escrowAddr), PRICE);
  check("멘토 잔고 (아직 0)", await token.balanceOf(mentor.address), 0n);

  say("답변이 확인되면 오라클이 지급한다 — /ops/mentoring/release 가 부르는 것");
  await mustRevert("멘티가 직접 지급 시도", asMentee.release(id1), "AccessControlUnauthorizedAccount");
  await asOracle.release(id1);
  check("멘토 잔고", await token.balanceOf(mentor.address), PRICE);
  check("에스크로 잔고 (비었음)", await token.balanceOf(escrowAddr), 0n);

  say("★ 같은 건을 두 번 지급할 수 없다 — 남의 예치금 절도 차단");
  // 상태 검사가 없으면 두 번째 release 가 다른 사람 예치금을 끌어다 쓴다.
  const id2 = await requestAndGetId(asMentee, escrow, mentor.address, STYLE);
  await mustRevert("id1 재지급", asOracle.release(id1), "RequestNotPending");
  check("에스크로 잔고 (id2 예치분 그대로)", await token.balanceOf(escrowAddr), PRICE);

  say("멘토가 거절하면 멘티에게 돌아간다");
  await mustRevert("남이 거절 시도", asMentee.decline(id2), "NotMentor");
  await asMentor.decline(id2);
  check("멘티 잔고 (환급됨)", await token.balanceOf(mentee.address), T(400) + PRICE);
  check("에스크로 잔고", await token.balanceOf(escrowAddr), 0n);

  say("일일 상한에 걸린다 — 오늘 2건까지");
  // 위에서 이미 2건(id1·id2) 받았다. 지급·거절로 끝났어도 "그날 받은 건수"는 줄지 않는다.
  checkNum("지금 요청 가능한가", await escrow.canRequest(mentor.address, STYLE), "false");
  await mustRevert("3번째 요청", asMentee.request(mentor.address, STYLE), "MentorDailyCap");

  say("무응답이면 마감(72h) 후 누구나 반환시킬 수 있다");
  await asMentor.setConfig(STYLE, PRICE, 10, true);
  const id3 = await requestAndGetId(asMentee, escrow, mentor.address, STYLE);
  await mustRevert("마감 전 반환", asMentee.refund(id3), "DeadlineNotExpired");
  await advancePastDeadline();
  // 반환은 권한을 안 본다 — 멘티 돈이 멘티에게 가는 것뿐이라 누가 가스를 내든 상관없다.
  await asOracle.refund(id3);
  check("멘티 잔고 (전액 회수)", await token.balanceOf(mentee.address), T(450));
  check("에스크로 잔고", await token.balanceOf(escrowAddr), 0n);

  say("마감 후에는 지급도 막힌다");
  await mustRevert("반환된 건 지급", asOracle.release(id3), "RequestNotPending");

  say("비활성 멘토에게는 예치할 수 없다");
  await asMentor.setConfig(STYLE, PRICE, 10, false);
  await mustRevert("비활성 멘토 요청", asMentee.request(mentor.address, STYLE), "MentorInactive");

  console.log("\n" + "═".repeat(64));
  console.log(" 전부 통과. 예치금은 지급·거절·마감반환 세 갈래로만 빠져나간다.");
  console.log(" 에스크로에 남은 잔고: " + fmt(await token.balanceOf(escrowAddr)));
  console.log("═".repeat(64) + "\n");
}

main().catch((e) => {
  console.error("\n❌ 시나리오 실패:", e.message);
  process.exitCode = 1;
});
