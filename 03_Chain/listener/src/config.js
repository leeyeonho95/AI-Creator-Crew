// 환경변수를 한 곳에서 읽고 검증한다.
//
// 시작 시점에 터뜨리는 게 목적이다. 주소가 비어 있거나 개인키 형식이 틀린 상태로
// 서버가 뜨면, 나중에 트랜잭션을 보내는 순간에야 알게 되고 그때는 원인이 멀리 있다.
"use strict";

const ZERO = "0x0000000000000000000000000000000000000000";

function required(name) {
  const v = process.env[name];
  if (!v || v.trim() === "") throw new Error(`환경변수 ${name} 가 비어 있다`);
  return v.trim();
}

function optional(name, fallback) {
  const v = process.env[name];
  return v && v.trim() !== "" ? v.trim() : fallback;
}

function address(name, { allowZero = false } = {}) {
  const v = optional(name, ZERO);
  if (!/^0x[0-9a-fA-F]{40}$/.test(v)) {
    throw new Error(`환경변수 ${name} 가 주소 형식이 아니다: ${v}`);
  }
  if (!allowZero && v.toLowerCase() === ZERO) {
    throw new Error(`환경변수 ${name} 가 0 주소다 — 배포 후 주소를 채워야 한다`);
  }
  return v;
}

function privateKey(name) {
  const v = required(name);
  if (!/^0x[0-9a-fA-F]{64}$/.test(v)) {
    // 값 자체는 절대 로그에 남기지 않는다.
    throw new Error(`환경변수 ${name} 가 개인키 형식이 아니다 (0x + 64자리 hex)`);
  }
  return v;
}

function load(env = process.env) {
  const prev = process.env;
  process.env = env;
  try {
    return {
      port: Number(optional("PORT", "3000")),
      nodeEnv: optional("NODE_ENV", "development"),

      chain: {
        rpcUrl: optional("CHAIN_RPC_URL", "https://rpc.ssafy-blockchain.com"),
        rpcWs: optional("CHAIN_RPC_WS", null),
        chainId: Number(optional("CHAIN_ID", "31221")),
        // confirmWatcher(-154) 설정. 스펙 §7 예시값을 기본값으로 둔다 — 데모 체인은
        // 블록이 빨라서 5초 폴링·3컨펌이면 충분하다.
        confirmations: Number(optional("CHAIN_CONFIRMATIONS", "3")),
        pollIntervalMs: Number(optional("CHAIN_POLL_INTERVAL_MS", "5000")),
        // 재시작 직후 backfill()이 relayer 트랜잭션을 다시 찾아볼 범위(블록 수).
        backfillBlocks: Number(optional("CHAIN_BACKFILL_BLOCKS", "500")),
      },

      relayerKey: privateKey("ADMIN_PRIVATE_KEY"),

      backend: {
        baseUrl: optional("BACKEND_BASE_URL", "http://backend:8080"),
        internalKey: required("INTERNAL_KEY"),
      },

      // 미배포 컨트랙트는 0 주소를 허용한다. 실제로 쓰려는 시점에
      // requireContract() 가 막는다 — 시작만으로 전체를 세우지 않는다.
      contracts: {
        season: address("CONTRACT_SEASON_ADDRESS", { allowZero: true }),
        token: address("CONTRACT_TOKEN_ADDRESS", { allowZero: true }),
        escrow: address("CONTRACT_ESCROW_ADDRESS", { allowZero: true }),
        work: address("CONTRACT_WORK_ADDRESS", { allowZero: true }),
      },
    };
  } finally {
    process.env = prev;
  }
}

// 아직 배포되지 않은 컨트랙트를 쓰려 할 때 명확히 막는다.
function requireContract(config, name) {
  const addr = config.contracts[name];
  if (!addr || addr.toLowerCase() === ZERO) {
    throw new Error(`${name} 컨트랙트가 아직 배포되지 않았다 (주소가 0)`);
  }
  return addr;
}

function isDeployed(config, name) {
  const addr = config.contracts[name];
  return Boolean(addr) && addr.toLowerCase() !== ZERO;
}

module.exports = { load, requireContract, isDeployed, ZERO };
