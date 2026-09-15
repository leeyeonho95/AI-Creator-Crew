// 블록체인 연동 서비스 진입점.
//
// 담당 범위 (기능명세서 7장)
//   1. 머클루트 빌더 + 시즌 봉인 스케줄러                     — (-208, -159)
//   2. 이벤트 구독 → Spring 콜백 (컨펌 대기 + backfill)       — (-154) ✅ 2026-09-11
//   3. 트랜잭션 실패 시 DB 레코드 voided 처리                 — (-154) ✅ 2026-09-11
//
// 가스 대납(EIP-712 릴레이)은 제거됐다. SSAFY 체인은 gasPrice 가 0 이라 사용자가
// MetaMask 로 컨트랙트를 직접 호출하면 되고, 대납할 비용이 없다. 릴레이어 키는
// 우리가 실행하는 트랜잭션(시즌 봉인·보상 지급·작품 지문)에만 쓴다.
//
// 2번·3번(-154)은 confirmWatcher.js + txStore.js로 구현했다 — Node가 자기 트랜잭션의
// SUBMITTED→CONFIRMED/VOIDED를 자체 저장소(메모리)로 추적하고, season/checkpoint 봉인이
// confirm되면 Spring에 POST /internal/chain/confirmed 로 1회 알린다(Chain_API_명세_v2.md
// §4 "예외"). `/chain/read/tx`는 폐쇄됐으므로(§1) 이 상태를 외부에 읽기 API로 내주지
// 않는다 — `/ops/tx/:txHash`가 내부 디버깅용으로만 있다.
"use strict";

// 로컬 실행용. 컨테이너에서는 docker-compose 가 환경변수를 주입하므로 .env 가 없어도 된다.
require("dotenv").config();

const express = require("express");
const { load } = require("./config");
const { createChain } = require("./chain");
const { createTxStore } = require("./txStore");
const { createConfirmWatcher } = require("./confirmWatcher");
const { readRoutes } = require("./routes/read");
const { opsRoutes } = require("./routes/ops");

function createApp(config, chain, store) {
  const app = express();
  app.disable("x-powered-by");
  app.use(express.json({ limit: "256kb" }));

  // `/chain/read`는 2026-09-11부로 폐쇄 결정됐다(Chain_API_명세_v2.md §0/§1) — Nginx가
  // 이 라우트를 프록시하지 않으므로 외부에서는 애초에 안 닿는다. 코드는 당장 지우지
  // 않고 남겨둔다(삭제는 별도 판단, README "동작하는 것" 절 참고).
  app.use("/chain/read", readRoutes(chain));
  // ★ Spring은 Docker 내부망으로 http://node:3000/ops/... 를 직접 호출한다 — `/chain` 접두사
  //   없음. `/chain/ops`는 Nginx 차단 규칙 이름일 뿐 실제 라우트가 아니다
  //   (Chain_API_명세_v2.md §0). 예전에 `/chain/ops`로 마운트돼 있었던 건 버그였다
  //   (2026-09-11 발견·수정).
  app.use("/ops", opsRoutes(chain, config, store));

  // 존재하지 않는 경로는 404. 경로 표면을 드러내지 않는다.
  app.use((req, res) => res.status(404).end());

  // 에러 응답 포맷을 API 명세서와 맞춘다.
  app.use((err, req, res, _next) => {
    // 확정 전 중복 호출. 장애가 아니라 "이미 보냈다"이므로 409 로 알린다.
    // 라우트마다 붙이면 새 엔드포인트에서 또 빠지므로 여기 한 곳에서 처리한다.
    if (err.isDuplicate) {
      return res.status(409).json({
        code: "DUPLICATE_IN_FLIGHT",
        message: "같은 요청이 이미 전송돼 확정을 기다리는 중이다. 재시도하지 말고 폴링할 것",
      });
    }
    const isRpc = /network|timeout|SERVER_ERROR|ECONN/i.test(err.message || "");
    const code = isRpc ? "RPC_ERROR" : "INTERNAL_ERROR";
    // 스택은 서버 로그에만. 응답에는 넣지 않는다.
    console.error(`[${code}] ${req.method} ${req.originalUrl}`, err.message);
    res.status(isRpc ? 503 : 500).json({ error: { code, message: err.message } });
  });

  return app;
}

function main() {
  const config = load();
  const chain = createChain(config);
  const store = createTxStore();
  const watcher = createConfirmWatcher(chain, store, config);
  const app = createApp(config, chain, store);

  const server = app.listen(config.port, () => {
    console.log(`chain-listener 시작 — 포트 ${config.port} (${config.nodeEnv})`);
    console.log(`  체인       chainId ${config.chain.chainId}`);
    console.log(`  릴레이어    ${chain.relayerAddress}`);
    console.log(`  배포된 컨트랙트:`);
    for (const name of ["season", "token", "escrow", "work"]) {
      console.log(`    ${name.padEnd(7)} ${chain.has(name) ? config.contracts[name] : "미배포"}`);
    }
    // Spring 은 Docker 내부망에서 컨테이너 이름(chain-listener)으로 붙는다. Nginx 는
    // 컨테이너가 아니라 호스트 설치라 애초에 컨테이너 이름을 못 쓰고(이전에 여기 적혀
    // 있던 설명은 그 부분이 틀렸었다, 2026-09-11 정정), `/chain/read` 폐쇄로 Nginx 가
    // 이 서비스에 붙을 일 자체가 없다.
    console.log("  호스트 포트는 열지 않는다. Spring 은 컨테이너 이름으로, Nginx 는 애초에 안 붙는다.");
  });

  // 재시작 직후 메모리 저장소가 비어 있으므로, 최근 블록에서 relayer 트랜잭션을 다시
  // 찾아 채운 뒤에 폴링을 시작한다(Jira -154 backfill).
  watcher
    .backfill()
    .catch((e) => console.error("[confirmWatcher] 백필 실패 — 폴링은 그대로 시작한다:", e.message))
    .finally(() => watcher.start());

  // 컨테이너 정지 시 진행 중 요청을 흘려보낸다.
  for (const sig of ["SIGTERM", "SIGINT"]) {
    process.on(sig, () => {
      console.log(`${sig} 수신 — 종료 중`);
      watcher.stop();
      server.close(() => process.exit(0));
    });
  }
}

if (require.main === module) {
  try {
    main();
  } catch (e) {
    // 설정 오류는 시작 시점에 터뜨린다. 개인키 값은 절대 로그에 남기지 않는다.
    console.error("시작 실패:", e.message);
    process.exit(1);
  }
}

module.exports = { createApp };
