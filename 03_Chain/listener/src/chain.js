// 체인 연결과 컨트랙트 인스턴스를 만든다.
//
// 이 서비스가 프로젝트에서 유일하게 프라이빗 키를 들고 있는 컴포넌트다.
// 사용자 트랜잭션은 브라우저가 MetaMask 로 직접 보낸다. 여기서는 우리가 실행하는
// 트랜잭션(시즌 봉인·보상 지급·작품 지문)만 서명한다 — 커스터디얼 경로를 만들지
// 않으므로 운영자가 유저 대신 서명할 수 없다.
"use strict";

const { ethers } = require("ethers");
const { isDeployed, requireContract } = require("./config");

const SEASON_ABI = require("./abi/SeasonRegistry.json");
const TOKEN_ABI = require("./abi/CrewToken.json");
const WORK_ABI = require("./abi/WorkRegistry.json");
const ESCROW_ABI = require("./abi/MentoringEscrow.json");

// 트랜잭션이 mined는 됐지만 revert된 경우(§7 VOIDED) 커스텀 에러 이름을 복원하는 데 쓴다.
// confirmWatcher는 범용 폴러라 tx별로 "어느 컨트랙트를 대상으로 했는지" 따로 기억해두지
// 않으므로, 네 컨트랙트의 에러를 모두 아는 인터페이스를 만들어 순서대로 시도한다.
const ALL_INTERFACES = [SEASON_ABI, TOKEN_ABI, WORK_ABI, ESCROW_ABI].map((abi) => new ethers.Interface(abi));

/** revert 데이터(hex)에서 커스텀 에러 이름·인자를 복원한다. 못 알아보면 null. */
function decodeRevertData(data) {
  if (!data) return null;
  for (const iface of ALL_INTERFACES) {
    try {
      const parsed = iface.parseError(data);
      if (parsed) return { errorName: parsed.name, args: Array.from(parsed.args) };
    } catch {
      // 이 인터페이스가 아는 에러가 아니다 — 다음 걸 시도한다.
    }
  }
  return null;
}

function createChain(config) {
  const provider = new ethers.JsonRpcProvider(config.chain.rpcUrl, {
    chainId: config.chain.chainId,
    name: "ssafy",
  });

  // 읽기 전용 인스턴스와 서명 가능한 인스턴스를 분리한다.
  // 조회 경로가 실수로 트랜잭션을 보낼 수 없게 한다.
  const relayer = new ethers.Wallet(config.relayerKey, provider);

  const cache = new Map();

  function contract(name, abi, { signed = false } = {}) {
    const key = `${name}:${signed}`;
    if (cache.has(key)) return cache.get(key);
    const addr = requireContract(config, name);
    const c = new ethers.Contract(addr, abi, signed ? relayer : provider);
    cache.set(key, c);
    return c;
  }

  return {
    provider,
    relayerAddress: relayer.address,

    /** 읽기 전용 SeasonRegistry */
    season: () => contract("season", SEASON_ABI),
    /** 봉인용 SeasonRegistry — SEALER_ROLE 필요 */
    seasonSigned: () => contract("season", SEASON_ABI, { signed: true }),

    /** 읽기 전용 CrewToken */
    token: () => contract("token", TOKEN_ABI),
    /** 보상 지급용 CrewToken — REWARD_MINTER_ROLE 필요 (배포 시 릴레이어 주소에 부여) */
    tokenSigned: () => contract("token", TOKEN_ABI, { signed: true }),

    /** 읽기 전용 WorkRegistry */
    work: () => contract("work", WORK_ABI),
    /** 작품 지문 등록용 WorkRegistry — ORACLE_ROLE 필요 (배포 시 릴레이어 주소에 부여) */
    workSigned: () => contract("work", WORK_ABI, { signed: true }),

    /** 읽기 전용 MentoringEscrow — 예치 상태 조회용 */
    escrow: () => contract("escrow", ESCROW_ABI),
    /** 멘토링 지급·반환용 MentoringEscrow — 지급은 ORACLE_ROLE 필요 (배포 시 릴레이어에 부여).
     *
     *  예치(request)와 거절(decline)은 각각 멘티·멘토 본인만 부를 수 있어 여기서 서명하지
     *  않는다.
     *
     *  반환(refund)은 여기서 서명한다. 마감 후 누구나 부를 수 있지만, 멘티가 알아채고 눌러야
     *  돈이 돌아오는 구조는 나쁘다 — MentoringEscrow.sol 의 refund 주석도 "실무에서는 Node
     *  스케줄러가 대신 누르고, 그게 죽어도 멘티에게 경로가 남는다"로 같은 그림을 그린다.
     *  릴레이어가 눌러도 안전한 이유는 조건(마감 경과)이 revert 로 걸려 있어서다 — 때가 안
     *  됐으면 우리도 못 누른다. 사용자 직접 호출 경로는 그대로 열려 있다.
     *  (2026-09-22: 예전 주석이 "사용자가 직접 내는 경로"였는데 스케줄러를 붙이며 정정) */
    escrowSigned: () => contract("escrow", ESCROW_ABI, { signed: true }),

    has: (name) => isDeployed(config, name),

    decodeRevertData,

    async status() {
      const [balance, blockNumber, nonce] = await Promise.all([
        provider.getBalance(relayer.address),
        provider.getBlockNumber(),
        provider.getTransactionCount(relayer.address, "pending"),
      ]);
      return {
        relayerAddress: relayer.address,
        ethBalance: ethers.formatEther(balance),
        blockNumber,
        pendingNonce: nonce,
      };
    },
  };
}

module.exports = { createChain, SEASON_ABI, TOKEN_ABI, WORK_ABI, ESCROW_ABI, decodeRevertData };
