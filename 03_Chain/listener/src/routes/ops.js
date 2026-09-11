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

/**
 * write 엔드포인트 공통 패턴 (Chain_API_명세_v2.md §2 "v2 공통 규칙"):
 *   1. eth_call(staticCall)로 먼저 dry-run
 *   2. revert 나면 트랜잭션을 만들지 않고 커스텀 에러를 그대로 위로 던진다
 *   3. 통과하면 실제로 브로드캐스트해서 tx를 반환한다
 *
 * ethers v6는 컨트랙트 ABI에 정의된 커스텀 에러를 static call 실패 시 자동으로
 * 디코드해서 err.revert = { name, args } 형태로 붙여준다. 그걸 그대로 쓴다.
 */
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
  return signedContract[method](...args);
}

function opsRoutes(chain, config) {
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

      res.status(202).json({ txHash: tx.hash, status: "pending", dayDate });
    } catch (e) {
      if (e.isRevert) return handleCheckpointRevert(e, res, req.body?.styleId);
      next(e);
    }
  });

  // ── 아래는 착수 예정 (구현 안 됨) ─────────────────────────
  //
  // POST /reward/signup          가입 보상      — CrewToken(-156) 배포 후 (ABI 아직 이 브랜치에 없음)
  // POST /reward/session-claim   세션 완주 보상  — 같음, claimSessionReward()로 연결 예정
  // POST /reward/game            안목 게임 보상  — 같음, claimGameReward()로 연결 예정
  // POST /reward-eligibility     봇 판정 반영    — CrewToken에 대응 함수 없음, 설계 필요
  // POST /work/register          작품 지문 등록  — WorkRegistry(-157) 필요
  // POST /mentoring/release      멘토링 지급     — MentoringEscrow(-207) 필요
  //
  // 스텁을 200 으로 두면 Spring 이 성공으로 오인한다. 501 로 명시한다.
  const pending = {
    "/reward/signup": "가입 보상 — CrewToken(-156) ABI 병합 후",
    "/reward/session-claim": "세션 완주 보상 — CrewToken(-156) ABI 병합 후",
    "/reward/game": "안목 게임 보상 — CrewToken(-156) ABI 병합 후",
    "/reward-eligibility": "봇 판정 반영 — CrewToken에 대응 함수 없음, 설계 필요",
    "/work/register": "작품 지문 등록 — WorkRegistry(-157) 착수 후",
    "/mentoring/release": "멘토링 지급 — MentoringEscrow(-207) 착수 후",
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

module.exports = { opsRoutes, internalAuth, dryRunThenSend };
