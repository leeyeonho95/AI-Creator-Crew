// 내부 전용 API — /ops/**  (Spring → Node)
//
// ★ 실제 호출 경로는 `/ops/...` (앞에 `/chain` 안 붙는다). Docker 내부망으로 Nginx를
//   거치지 않고 Spring이 직접 호출한다. `/chain/ops/*`는 Nginx 라우팅 표에서 "이 경로는
//   외부에 항상 404"라는 차단 규칙의 이름일 뿐, 실제 Express 라우트가 아니다
//   (Chain_API_명세_v2.md §0). index.js에 `/ops`로 마운트한다.
//
// ★ Nginx 에서 이 location 을 만들지 않는다. 만들 경우 return 404 로 막는다
//   (403 은 엔드포인트가 존재한다는 사실 자체를 노출한다).
//
// 보상 위조 경로가 이 분리로 닫힌다. claimSessionReward 가 외부에서 호출 가능하면
// 아무나 sessionId 를 만들어 토큰을 발행시킬 수 있다 — Node 는 세션 완주 사실을
// 모르고, 그 근거는 Spring 의 vote_sessions 에만 있다.
"use strict";

const express = require("express");
const { ethers } = require("ethers");
const { createTxStore } = require("../txStore");

// 내부망 + 헤더 키. 컨테이너 내부에서만 붙는 것을 전제한다.
function internalAuth(config) {
  return (req, res, next) => {
    const key = req.get("X-Internal-Api-Key");
    if (!key || key !== config.backend.internalKey) {
      // 존재를 알려주지 않는다.
      return res.status(404).end();
    }
    next();
  };
}

const HEX32 = /^0x[0-9a-fA-F]{64}$/;
const ZERO_HASH = "0x" + "0".repeat(64);

function isHex32(v) {
  return typeof v === "string" && HEX32.test(v);
}

const ADDRESS_RE = /^0x[0-9a-fA-F]{40}$/;
const DECIMAL_RE = /^\d+(\.\d+)?$/;

function isAddress(v) {
  return typeof v === "string" && ADDRESS_RE.test(v);
}

// WorkRegistry.Origin enum (WorkRegistry.sol) — 문자열로 받아 컨트랙트가 기대하는
// uint8로 변환한다. 스타일 트랜잭션 노출 필드(amount 등)와 같은 이유로, 온체인 raw
// 정수(0/1)를 그대로 요청 바디에 노출하지 않는다.
const ORIGIN_MAP = { generated: 0, uploaded: 1 };

// 토큰 금액은 v2 스펙대로 "사람이 읽는 단위" 10진 문자열로 받는다(예: "20", "15.5").
// wei(18자리 정수)로 직접 받지 않는 이유: Spring 쪽에서 BigInteger 없이 다루기 쉽고,
// season/checkpoint의 hex 필드처럼 온체인 raw 값을 그대로 노출하지 않는 편이 실수를 줄인다.
// 소수점 18자리를 넘는 값은 parseUnits가 던지므로 여기서 그대로 400으로 변환한다.
function parseTokenAmount(v) {
  if (typeof v !== "string" || !DECIMAL_RE.test(v)) return null;
  try {
    return ethers.parseUnits(v, 18);
  } catch {
    return null;
  }
}

/**
 * write 엔드포인트 공통 패턴 (Chain_API_명세_v2.md §2 "v2 공통 규칙"):
 *   1. eth_call(staticCall)로 먼저 dry-run
 *   2. revert 나면 트랜잭션을 만들지 않고 커스텀 에러를 그대로 위로 던진다
 *   3. 통과하면 실제로 브로드캐스트해서 tx를 반환한다
 *
 * ethers v6는 컨트랙트 ABI에 정의된 커스텀 에러를 static call 실패 시 자동으로
 * 디코드해서 err.revert = { name, args } 형태로 붙여준다. 그걸 그대로 쓴다.
 */
/** 같은 요청이 확정 전에 또 들어온 경우를 가려낸다.
 *
 *  dry-run 은 아직 체인 상태가 안 바뀌어 통과하고, nonce 와 calldata 가 같아
 *  **바이트까지 동일한 트랜잭션**이 만들어진다. 노드는 그걸 "이미 아는 트랜잭션"
 *  으로 거절한다. 장애가 아니라 중복이므로 그렇게 알려야 한다 — 500 으로 내보내면
 *  Spring 이 실패로 보고 재시도해서 상황을 더 악화시킨다. 실제로 첫 호출은 성공해
 *  있으므로 재시도가 아니라 폴링이 맞다. */
function isDuplicateSubmission(e) {
  const msg = [e?.shortMessage, e?.message, e?.error?.message, e?.info?.error?.message]
    .filter(Boolean)
    .join(" ")
    .toLowerCase();
  return /known transaction|already known|nonce too low|replacement transaction underpriced/.test(msg);
}

async function dryRunThenSend(signedContract, method, args) {
  try {
    await signedContract[method].staticCall(...args);
  } catch (e) {
    if (e.revert) {
      const err = new Error(e.revert.name);
      err.isRevert = true;
      err.errorName = e.revert.name;
      err.errorArgs = e.revert.args;
      throw err;
    }
    // 디코드 안 되는 에러(RPC 장애 등)는 그대로 위로 — 공통 에러 핸들러가 처리한다.
    throw e;
  }

  try {
    return await signedContract[method](...args);
  } catch (e) {
    if (isDuplicateSubmission(e)) {
      const err = new Error("같은 요청이 이미 전송돼 확정을 기다리는 중이다");
      err.isDuplicate = true;
      throw err;
    }
    throw e;
  }
}

// store는 기본값을 둔다 — 기존 테스트/호출부가 store 없이 opsRoutes(chain, config)를
// 그대로 불러도 깨지지 않게 하기 위해서다. 실제 서버(index.js)는 index.js에서 만든
// 하나의 store를 confirmWatcher와 공유해서 넘긴다.
function opsRoutes(chain, config, store = createTxStore()) {
  const router = express.Router();
  router.use(internalAuth(config));
  router.use(express.json({ limit: "64kb" }));

  // 운영 모니터링. gasPrice 가 0 이라 잔액은 막히는 원인이 아니지만, nonce 와
  // 블록 높이는 릴레이어가 살아 있는지 보는 지표다.
  router.get("/health", async (req, res, next) => {
    try {
      const status = await chain.status();
      res.json({
        ...status,
        contracts: {
          season: chain.has("season"),
          token: chain.has("token"),
          escrow: chain.has("escrow"),
          work: chain.has("work"),
        },
      });
    } catch (e) {
      next(e);
    }
  });

  // ── POST /ops/season/seal ────────────────────────────────
  router.post("/season/seal", async (req, res, next) => {
    try {
      if (!chain.has("season")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "SeasonRegistry 미배포" } });
      }
      const b = req.body || {};
      const {
        styleId, seasonNo, startsAt, endsAt, matchCount, workCount,
        datasetRoot, eloParamsHash, rankingHash, voterAuditRoot,
      } = b;

      if (
        !Number.isInteger(styleId) || styleId < 0 || styleId > 255 ||
        !Number.isInteger(seasonNo) || seasonNo < 0 ||
        !Number.isInteger(startsAt) || !Number.isInteger(endsAt) ||
        !Number.isInteger(matchCount) || !Number.isInteger(workCount)
      ) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "필드 타입/범위 오류" } });
      }
      if (!isHex32(datasetRoot) || !isHex32(eloParamsHash)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "datasetRoot/eloParamsHash는 32바이트 hex여야 한다" } });
      }
      const ranking = rankingHash ?? ZERO_HASH;
      const voterAudit = voterAuditRoot ?? ZERO_HASH;
      if (!isHex32(ranking) || !isHex32(voterAudit)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "rankingHash/voterAuditRoot는 32바이트 hex여야 한다" } });
      }

      const contract = chain.seasonSigned();
      const tx = await dryRunThenSend(contract, "sealSeason", [
        styleId, seasonNo, startsAt, endsAt, matchCount, workCount,
        datasetRoot, eloParamsHash, ranking, voterAudit,
      ]);

      // kind: "season-seal" — confirmWatcher가 CONFIRMED 확인 시 Spring에
      // POST /internal/chain/confirmed 로 1회 알린다(§4 "예외", Jira -154).
      store.record(tx.hash, { kind: "season-seal", meta: { styleId, seasonNo } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleSealRevert(e, res);
      next(e);
    }
  });

  // ── POST /ops/checkpoint/seal ────────────────────────────
  // dayDate는 클라이언트가 안 보낸다 — 브로드캐스트 직전 온체인 today()를 조회해
  // dayDate = onchainToday - 1 로 계산한다 (Chain_API_명세_v2.md §2 "v2 수정").
  router.post("/checkpoint/seal", async (req, res, next) => {
    try {
      if (!chain.has("season")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "SeasonRegistry 미배포" } });
      }
      const b = req.body || {};
      const { styleId, dailyRoot } = b;

      if (!Number.isInteger(styleId) || styleId < 0 || styleId > 255) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "styleId 범위 오류" } });
      }
      if (!isHex32(dailyRoot)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "dailyRoot는 32바이트 hex여야 한다" } });
      }

      const readContract = chain.season();
      const onchainToday = Number(await readContract.today());
      const dayDate = onchainToday - 1;

      const contract = chain.seasonSigned();
      const tx = await dryRunThenSend(contract, "sealDailyCheckpoint", [styleId, dayDate, dailyRoot]);

      store.record(tx.hash, { kind: "checkpoint-seal", meta: { styleId, dayDate } });

      res.status(202).json({ txHash: tx.hash, status: "pending", dayDate });
    } catch (e) {
      if (e.isRevert) return handleCheckpointRevert(e, res, req.body?.styleId);
      next(e);
    }
  });

  // ── POST /ops/reward/session-claim ───────────────────────
  // 세션 완주 보상 (Jira -161). Spring이 vote_sessions에서 완주·자격을 확인한 뒤 호출한다 —
  // 여기서는 sessionId 재사용만 막고(rewardedSessions), 자격 판정은 하지 않는다.
  router.post("/reward/session-claim", async (req, res, next) => {
    try {
      if (!chain.has("token")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "CrewToken 미배포" } });
      }
      const b = req.body || {};
      const { voterAddress, sessionId, pairCount } = b;

      if (!isAddress(voterAddress)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "voterAddress는 0x 주소여야 한다" } });
      }
      if (!Number.isInteger(sessionId) || sessionId < 0) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "sessionId는 0 이상 정수여야 한다" } });
      }
      if (!Number.isInteger(pairCount) || pairCount < 0 || pairCount > 65535) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "pairCount는 0~65535 정수여야 한다" } });
      }

      const contract = chain.tokenSigned();
      const tx = await dryRunThenSend(contract, "claimSessionReward", [voterAddress, sessionId, pairCount]);

      // reward/work 계열은 Spring 알림 대상이 아니다(§4) — 이미 Spring이 자기 트리거로
      // 호출해 202를 받아갔다. 그래도 Node 내부 재시도 판단을 위해 상태는 추적해 둔다.
      store.record(tx.hash, { kind: "reward-session-claim", meta: { voterAddress, sessionId } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleRewardRevert(e, res);
      next(e);
    }
  });

  // ── POST /ops/reward/game ────────────────────────────────
  // 안목 게임 세트 보상 (Jira -161). 세트당 단가는 오프체인에서 계산해 amount로 넘긴다.
  router.post("/reward/game", async (req, res, next) => {
    try {
      if (!chain.has("token")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "CrewToken 미배포" } });
      }
      const b = req.body || {};
      const { playerAddress, setId, amount } = b;

      if (!isAddress(playerAddress)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "playerAddress는 0x 주소여야 한다" } });
      }
      if (!Number.isInteger(setId) || setId < 0) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "setId는 0 이상 정수여야 한다" } });
      }
      const wei = parseTokenAmount(amount);
      if (wei === null) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "amount는 10진 토큰 수량 문자열이어야 한다(예: \"15\")" } });
      }

      const contract = chain.tokenSigned();
      const tx = await dryRunThenSend(contract, "claimGameReward", [playerAddress, setId, wei]);

      store.record(tx.hash, { kind: "reward-game", meta: { playerAddress, setId } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleRewardRevert(e, res);
      next(e);
    }
  });

  // ── POST /ops/reward/accrued ─────────────────────────────
  // 지갑 연결 전 오프체인 원장(token_ledger)에 쌓인 적립분(가입 보상 40 T 포함)을 지갑
  // 연결 시점에 한 번에 mint한다(Jira -161 "★ 추가 요구사항"). 원래 "/reward/signup"으로
  // 스텁돼 있었지만, 실제 필요는 "가입 시점의 즉시 지급"이 아니라 "지갑이 생기는 시점의
  // 일괄 정산"이라 이름을 바꿨다 — 데모처럼 가입과 동시에 지갑이 있는 경우도 이 경로를
  // 그대로 쓴다(가입 보상만 담아 1회 호출). 주소당 1회만 허용되고(accruedSettled),
  // 두 번째 호출은 409 ALREADY_SETTLED로 막힌다.
  router.post("/reward/accrued", async (req, res, next) => {
    try {
      if (!chain.has("token")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "CrewToken 미배포" } });
      }
      const b = req.body || {};
      const { address, amount } = b;

      if (!isAddress(address)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "address는 0x 주소여야 한다" } });
      }
      const wei = parseTokenAmount(amount);
      if (wei === null) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "amount는 10진 토큰 수량 문자열이어야 한다(예: \"100\")" } });
      }

      const contract = chain.tokenSigned();
      const tx = await dryRunThenSend(contract, "claimAccruedReward", [address, wei]);

      store.record(tx.hash, { kind: "reward-accrued", meta: { address } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleRewardRevert(e, res);
      next(e);
    }
  });

  // ── POST /ops/work/register ──────────────────────────────
  // 작품 지문 등록 (Jira -157, WRK-03). register()는 ORACLE_ROLE(릴레이어)만 호출한다 —
  // "이 창작자가 이 작품을 만들었다"는 판정은 오프체인 검수(moderation_logs)에서 이미
  // 끝나 있고, 여기서는 그 결과를 사후 수정 불가능하게 온체인에 봉인만 한다. 동일
  // contentHash 재등록은 DuplicateContent로 막힌다(WRK-03) — 파일 자체의 재등록 방지이지
  // "이 창작자가 다시 등록"을 막는 게 아니다(컨트랙트는 creatorAddress별로 구분하지 않음).
  router.post("/work/register", async (req, res, next) => {
    try {
      if (!chain.has("work")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "WorkRegistry 미배포" } });
      }
      const b = req.body || {};
      const { styleId, contentHash, metadataHash, origin, creatorAddress, metadataURI } = b;

      if (!Number.isInteger(styleId) || styleId < 0 || styleId > 255) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "styleId는 0~255 정수여야 한다" } });
      }
      if (!isHex32(contentHash) || !isHex32(metadataHash)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "contentHash/metadataHash는 32바이트 hex여야 한다" } });
      }
      if (typeof origin !== "string" || !Object.prototype.hasOwnProperty.call(ORIGIN_MAP, origin)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: 'origin은 "generated" 또는 "uploaded"여야 한다' } });
      }
      if (!isAddress(creatorAddress)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "creatorAddress는 0x 주소여야 한다" } });
      }
      if (typeof metadataURI !== "string" || metadataURI.length === 0) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "metadataURI는 빈 문자열일 수 없다" } });
      }

      const contract = chain.workSigned();
      const tx = await dryRunThenSend(contract, "register", [
        styleId, contentHash, metadataHash, ORIGIN_MAP[origin], creatorAddress, metadataURI,
      ]);

      store.record(tx.hash, { kind: "work-register", meta: { contentHash, creatorAddress } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleWorkRevert(e, res);
      next(e);
    }
  });

  // ── POST /ops/mentoring/release ──────────────────────────
  // 멘토가 답변을 올리고 Spring 이 그걸 확정했을 때, 예치된 토큰을 멘토에게 넘긴다
  // (Jira -207, 기술 스펙 2-3). 예치(request)·거절(decline)과 달리 이것만 릴레이어가
  // 서명하는 이유는, "답변이 실제로 등록됐는가"가 오프체인 사실이라 온체인에서 증명할
  // 방법이 없기 때문이다 — ORACLE_ROLE 이 그 판정을 대신한다.
  //
  // requestId 는 컨트랙트가 발급한다(nextRequestId). Spring 은 사용자의 request() 트랜잭션이
  // 낸 Requested 이벤트에서 id 를 받아 저장해 두고 여기에 넘긴다. 우리가 id 를 만들지 않는
  // 이유는 MentoringEscrow.sol 주석에 있다 — 같은 id 로 두 번 부르면 앞선 예치금이 영구히
  // 잠긴다.
  router.post("/mentoring/release", async (req, res, next) => {
    try {
      if (!chain.has("escrow")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "MentoringEscrow 미배포" } });
      }
      const b = req.body || {};
      const { requestId } = b;

      if (!Number.isInteger(requestId) || requestId < 1) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "requestId는 1 이상 정수여야 한다" } });
      }

      const contract = chain.escrowSigned();
      const tx = await dryRunThenSend(contract, "release", [requestId]);

      store.record(tx.hash, { kind: "mentoring-release", meta: { requestId } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleMentoringRevert(e, res);
      next(e);
    }
  });

  // ── POST /ops/mentoring/refund ───────────────────────────
  // 72시간이 지난 예치를 멘티에게 돌려준다.
  //
  // refund 는 컨트랙트에서 permissionless 다 — 조건(마감 경과)을 revert 로 확실히 걸고
  // 호출은 열어두면, 조건이 안 맞을 때 아무도 성공할 수 없고 조건이 맞으면 멘티가 직접
  // 회수할 수 있다. 그래서 여기서 릴레이어가 눌러도 안전하다: 우리가 할 수 있는 일은
  // "때가 된 것을 대신 눌러주는 것"뿐이고, 때가 안 됐으면 우리도 못 누른다.
  //
  // 대신 눌러주는 이유는 멘티가 알아채고 눌러야 돈이 돌아오는 구조가 나쁘기 때문이다.
  // MentoringEscrow.sol 의 refund 주석도 "실무에서는 Node 스케줄러가 대신 누르고, 그게
  // 죽어도 멘티에게 경로가 남는다"로 같은 그림을 그린다.
  //
  // ⚠ chain.js 의 escrowSigned 주석은 "반환은 사용자가 직접 내는 경로"라고 적혀 있다.
  //    컨트랙트 주석과 어긋나서 컨트랙트 쪽을 따랐다. 확인이 필요하다.
  router.post("/mentoring/refund", async (req, res, next) => {
    try {
      if (!chain.has("escrow")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "MentoringEscrow 미배포" } });
      }
      const { requestId } = req.body || {};

      if (!Number.isInteger(requestId) || requestId < 1) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "requestId는 1 이상 정수여야 한다" } });
      }

      const contract = chain.escrowSigned();
      const tx = await dryRunThenSend(contract, "refund", [requestId]);

      store.record(tx.hash, { kind: "mentoring-refund", meta: { requestId } });

      res.status(202).json({ txHash: tx.hash, status: "pending" });
    } catch (e) {
      if (e.isRevert) return handleMentoringRevert(e, res);
      next(e);
    }
  });

  // ── GET /tx/:txHash — 내부 전용 상태 조회 (Jira -154) ─────
  // `/chain/read/tx`는 폐쇄됐다(Chain_API_명세_v2.md §1) — 이건 그 대체가 아니라
  // 내부 디버깅/운영용이다. Spring/프론트는 여전히 공개 RPC로 직접 확인해야 한다.
  router.get("/tx/:txHash", (req, res) => {
    const record = store.get(req.params.txHash);
    if (!record) {
      return res.status(404).json({ error: { code: "TX_NOT_FOUND" } });
    }
    res.json(record);
  });

  // ── 아래는 착수 예정 (구현 안 됨) ─────────────────────────
  //
  // POST /reward-eligibility     봇 판정 반영    — CrewToken에 대응 함수 없음(온체인 자격
  //                               판정은 -161 스펙상 도입하지 않는다). Spring/오프체인 설계 필요
  //
  // 스텁을 200 으로 두면 Spring 이 성공으로 오인한다. 501 로 명시한다.
  const pending = {
    "/reward-eligibility": "봇 판정 반영 — 온체인 자격 판정 없음, Spring 설계 필요",
  };

  for (const [path, reason] of Object.entries(pending)) {
    router.post(path, (req, res) => {
      res.status(501).json({
        error: { code: "NOT_IMPLEMENTED", message: reason },
      });
    });
  }

  return router;
}

function handleSealRevert(e, res) {
  switch (e.errorName) {
    case "AlreadySealed":
      return res.status(409).json({ code: "ALREADY_SEALED", seasonKey: e.errorArgs[0] });
    case "InvalidPeriod":
      return res.status(400).json({ code: "INVALID_PERIOD" });
    case "EmptyRoot":
      return res.status(400).json({ code: "EMPTY_ROOT" });
    case "EmptyDataset":
      return res.status(400).json({ code: "EMPTY_DATASET" });
    default:
      return res.status(400).json({ code: "VALIDATION_ERROR", message: e.errorName });
  }
}

function handleRewardRevert(e, res) {
  switch (e.errorName) {
    case "AlreadyRewarded":
      return res.status(409).json({ code: "ALREADY_REWARDED", id: e.errorArgs[0]?.toString?.() });
    case "AlreadySettled":
      return res.status(409).json({ code: "ALREADY_SETTLED", address: e.errorArgs[0] });
    case "DailyCapExceeded":
      return res.status(409).json({
        code: "DAILY_CAP_EXCEEDED",
        address: e.errorArgs[0],
        day: Number(e.errorArgs[1]),
      });
    case "SupplyCapExceeded":
      return res.status(409).json({ code: "SUPPLY_CAP_EXCEEDED" });
    case "InvalidAmount":
      return res.status(400).json({ code: "INVALID_AMOUNT" });
    case "AccruedTooLarge":
      return res.status(400).json({ code: "ACCRUED_TOO_LARGE" });
    default:
      return res.status(400).json({ code: "VALIDATION_ERROR", message: e.errorName });
  }
}

// MentoringEscrow 의 Status enum. revert 인자로 돌아오는 숫자를 Spring 이 읽을 수 있는
// 이름으로 바꾼다(MentoringEscrow.sol 의 enum 순서와 같아야 한다).
const ESCROW_STATUS = ["None", "Requested", "Released", "Declined", "Refunded"];

function handleMentoringRevert(e, res) {
  switch (e.errorName) {
    case "RequestNotPending": {
      const id = e.errorArgs[0]?.toString?.();
      const status = ESCROW_STATUS[Number(e.errorArgs[1])] ?? String(e.errorArgs[1]);
      // status가 None이면 그 id로 예치된 적이 없다 — 잘못된 id다. 나머지는 이미 종료된
      // 건이라 재시도해도 결과가 같다. Spring이 재시도할지 말지를 이 둘로 구분한다.
      if (status === "None") {
        return res.status(404).json({ error: { code: "REQUEST_NOT_FOUND", requestId: id } });
      }
      return res.status(409).json({ error: { code: "REQUEST_NOT_PENDING", requestId: id, status } });
    }
    case "DeadlineNotExpired": {
      // 아직 때가 안 됐다. 재시도하면 언젠가 성공하므로 실패로 기록하면 안 된다.
      const id = e.errorArgs[0]?.toString?.();
      return res.status(409).json({ error: { code: "DEADLINE_NOT_EXPIRED", requestId: id } });
    }
    case "TransferFailed":
      return res.status(502).json({ error: { code: "TRANSFER_FAILED" } });
    case "AccessControlUnauthorizedAccount":
      // 릴레이어에 ORACLE_ROLE 이 없다. 설정 문제라 재시도로 풀리지 않는다.
      return res.status(500).json({ error: { code: "MISSING_ORACLE_ROLE", account: e.errorArgs[0] } });
    default:
      return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: e.errorName } });
  }
}

function handleWorkRevert(e, res) {
  switch (e.errorName) {
    case "DuplicateContent":
      return res.status(409).json({
        code: "DUPLICATE_CONTENT",
        contentHash: e.errorArgs[0],
        existingWorkId: Number(e.errorArgs[1]),
      });
    case "EmptyContentHash":
      return res.status(400).json({ code: "EMPTY_CONTENT_HASH" });
    case "EmptyMetadataHash":
      return res.status(400).json({ code: "EMPTY_METADATA_HASH" });
    case "InvalidCreatorAddress":
      return res.status(400).json({ code: "INVALID_CREATOR_ADDRESS" });
    default:
      return res.status(400).json({ code: "VALIDATION_ERROR", message: e.errorName });
  }
}

function handleCheckpointRevert(e, res, styleId) {
  switch (e.errorName) {
    case "AlreadyCheckpointed":
      return res.status(409).json({
        code: "ALREADY_CHECKPOINTED",
        styleId: Number(e.errorArgs[0]),
        dayDate: Number(e.errorArgs[1]),
      });
    case "EmptyRoot":
      return res.status(400).json({ code: "EMPTY_ROOT" });
    case "FutureCheckpoint":
      return res.status(400).json({ code: "FUTURE_CHECKPOINT" });
    default:
      return res.status(400).json({ code: "VALIDATION_ERROR", message: e.errorName });
  }
}

module.exports = { opsRoutes, internalAuth, dryRunThenSend, isDuplicateSubmission, ORIGIN_MAP };
