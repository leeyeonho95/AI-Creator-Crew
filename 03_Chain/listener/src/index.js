// 블록체인 연동 서비스 진입점.
//
// 담당 범위 (기능명세서 7장)
//   1. 머클루트 빌더 + 시즌 봉인 스케줄러                     — (-208, -159)
//   2. 이벤트 구독 → Spring 콜백 (컨펌 대기 + backfill)       — (-154)
//   3. 트랜잭션 실패 시 DB 레코드 voided 처리                 — (-154)
//
// 가스 대납(EIP-712 릴레이)은 제거됐다. SSAFY 체인은 gasPrice 가 0 이라 사용자가
// MetaMask 로 컨트랙트를 직접 호출하면 되고, 대납할 비용이 없다. 릴레이어 키는
// 우리가 실행하는 트랜잭션(시즌 봉인·보상 지급·작품 지문)에만 쓴다.
//
// 현재는 스캐폴딩 + 공개 조회만 동작한다. 나머지는 각 컨트랙트 착수 시 붙인다.
"use strict";

// 로컬 실행용. 컨테이너에서는 docker-compose 가 환경변수를 주입하므로 .env 가 없어도 된다.
require("dotenv").config();

const express = require("express");
const { load } = require("./config");
const { createChain } = require("./chain");
const { readRoutes } = require("./routes/read");
const { opsRoutes } = require("./routes/ops");

function createApp(config, chain) {
  const app = express();
  app.disable("x-powered-by");
  app.use(express.json({ limit: "256kb" }));

  app.use("/chain/read", readRoutes(chain));
  // ★ Spring은 Docker 내부망으로 http://node:3000/ops/... 를 직접 호출한다 — `/chain` 접두사
  //   없음. `/chain/ops`는 Nginx 차단 규칙 이름일 뿐 실제 라우트가 아니다
  //   (Chain_API_명세_v2.md §0). 예전에 `/chain/ops`로 마운트돼 있었던 건 버그였다
  //   (2026-09-11 발견·수정).
  app.use("/ops", opsRoutes(chain, config));

  // 존재하지 않는 경로는 404. 경로 표면을 드러내지 않는다.
  app.use((req, res) => res.status(404).end());

  // 에러 응답 포맷을 API 명세서와 맞춘다.
  app.use((err, req, res, _next) => {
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
  const app = createApp(config, chain);

  const server = app.listen(config.port, () => {
    console.log(`chain-listener 시작 — 포트 ${config.port} (${config.nodeEnv})`);
    console.log(`  체인       chainId ${config.chain.chainId}`);
    console.log(`  릴레이어    ${chain.relayerAddress}`);
    console.log(`  배포된 컨트랙트:`);
    for (const name of ["season", "token", "escrow", "work"]) {
      console.log(`    ${name.padEnd(7)} ${chain.has(name) ? config.contracts[name] : "미배포"}`);
    }
    console.log("  호스트 포트는 열지 않는다. Nginx·Spring 이 컨테이너 이름으로 붙는다.");
  });

  // 컨테이너 정지 시 진행 중 요청을 흘려보낸다.
  for (const sig of ["SIGTERM", "SIGINT"]) {
    process.on(sig, () => {
      console.log(`${sig} 수신 — 종료 중`);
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
