// 내부 전용 API — /chain/ops/**  (Spring → Node)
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

function opsRoutes(chain, config) {
  const router = express.Router();
  router.use(internalAuth(config));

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

  // ── 아래는 착수 예정 (구현 안 됨) ─────────────────────────
  //
  // POST /chain/ops/season/seal          시즌 봉인      — 머클루트 빌더(-208) 필요
  // POST /chain/ops/season/checkpoint    일 체크포인트   — 같음
  // POST /chain/ops/reward/signup        가입 보상      — CrewToken(-156) 필요
  // POST /chain/ops/reward/session-claim 세션 완주 보상  — 같음
  // POST /chain/ops/reward/game          안목 게임 보상  — 같음
  // POST /chain/ops/reward-eligibility   봇 판정 반영    — 같음
  // POST /chain/ops/work/register        작품 지문 등록  — WorkRegistry(-157) 필요
  // POST /chain/ops/mentoring/release    멘토링 지급     — MentoringEscrow(-207) 필요
  //
  // 스텁을 200 으로 두면 Spring 이 성공으로 오인한다. 501 로 명시한다.
  const pending = {
    "/season/seal": "SeasonRegistry 봉인 — 머클루트 빌더(-208) 착수 후",
    "/season/checkpoint": "일 단위 체크포인트 — 머클루트 빌더(-208) 착수 후",
    "/reward/signup": "가입 보상 — CrewToken(-156) 착수 후",
    "/reward/session-claim": "세션 완주 보상 — CrewToken(-156) 착수 후",
    "/reward/game": "안목 게임 보상 — CrewToken(-156) 착수 후",
    "/reward-eligibility": "봇 판정 반영 — CrewToken(-156) 착수 후",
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

module.exports = { opsRoutes, internalAuth };
