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

    has: (name) => isDeployed(config, name),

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

module.exports = { createChain, SEASON_ABI, TOKEN_ABI, WORK_ABI };
