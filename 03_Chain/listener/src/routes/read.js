// 공개 조회 API — /chain/read/**
//
// Nginx 를 경유해 완전 공개된다(인증 없음, IP 레이트리밋만).
//
// ★ 검증 화면(SC-28)은 이 API 를 신뢰 소스로 쓰지 않는다.
//   브라우저가 공개 RPC 로 컨트랙트를 직접 조회해 이 값과 대조해야 독립적인
//   검증이 성립한다. 우리 서버가 "일치합니다" 라고만 알려주는 구조는 검증이 아니다.
//   이 엔드포인트는 UI 보조용이다.
"use strict";

const express = require("express");

function readRoutes(chain) {
  const router = express.Router();

  // 시즌 봉인값 조회 (표시용)
  router.get("/season/:styleId/:seasonNo", async (req, res, next) => {
    try {
      const styleId = Number(req.params.styleId);
      const seasonNo = Number(req.params.seasonNo);
      if (!Number.isInteger(styleId) || styleId < 0 || styleId > 255) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "styleId 범위 오류" } });
      }
      if (!Number.isInteger(seasonNo) || seasonNo < 0) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "seasonNo 범위 오류" } });
      }
      if (!chain.has("season")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "SeasonRegistry 미배포" } });
      }

      const c = chain.season();
      const s = await c.getSeason(styleId, seasonNo);

      // 봉인 전에는 revert 가 아니라 sealedAt == 0 인 빈 구조체가 온다.
      if (s.sealedAt === 0n) {
        return res.status(404).json({
          error: { code: "SEASON_NOT_SEALED", message: "아직 봉인되지 않은 시즌" },
        });
      }

      res.json({
        seasonKey: await c.seasonKeyOf(styleId, seasonNo),
        styleId: Number(s.styleId),
        seasonNo: Number(s.seasonNo),
        startsAt: Number(s.startsAt),
        endsAt: Number(s.endsAt),
        matchCount: Number(s.matchCount),
        workCount: Number(s.workCount),
        datasetRoot: s.datasetRoot,
        eloParamsHash: s.eloParamsHash,
        rankingHash: s.rankingHash,
        voterAuditRoot: s.voterAuditRoot,
        sealedAt: Number(s.sealedAt),
      });
    } catch (e) {
      next(e);
    }
  });

  // 일 단위 중간 체크포인트 조회
  // dayDate 는 KST 에폭 일수(uint32). (block.timestamp + 9h) / 86400 과 같은 값이다.
  // 2026-09-09 → 20705. YYYYMMDD 형식이 아니다.
  router.get("/checkpoint/:styleId/:dayDate", async (req, res, next) => {
    try {
      if (!chain.has("season")) {
        return res.status(503).json({ error: { code: "NOT_DEPLOYED", message: "SeasonRegistry 미배포" } });
      }
      const styleId = Number(req.params.styleId);
      const dayDate = Number(req.params.dayDate);
      const root = await chain.season().dailyCheckpointOf(styleId, dayDate);
      res.json({ styleId, dayDate, dailyRoot: root });
    } catch (e) {
      next(e);
    }
  });

  // 트랜잭션 상태 — 202 를 최종 성공으로 오인하지 않게 하는 용도
  router.get("/tx/:txHash", async (req, res, next) => {
    try {
      const { txHash } = req.params;
      if (!/^0x[0-9a-fA-F]{64}$/.test(txHash)) {
        return res.status(400).json({ error: { code: "VALIDATION_ERROR", message: "txHash 형식 오류" } });
      }

      const receipt = await chain.provider.getTransactionReceipt(txHash);
      if (!receipt) {
        const tx = await chain.provider.getTransaction(txHash);
        return res.json({
          txHash,
          status: tx ? "pending" : "not_found",
          confirmations: 0,
          blockNumber: null,
        });
      }

      res.json({
        txHash,
        status: receipt.status === 1 ? "confirmed" : "failed",
        confirmations: await receipt.confirmations(),
        blockNumber: receipt.blockNumber,
      });
    } catch (e) {
      next(e);
    }
  });

  return router;
}

module.exports = { readRoutes };
