// 공개 RPC 로 봉인된 시즌을 읽는다.
//
// 우리 API 를 거치지 않는 게 핵심이다. 검증 화면의 전제가 "우리 서버를 믿지 않아도
// 된다" 인데 봉인값을 우리 API 로 받아오면 그 전제가 무너진다. 싸피 체인 RPC 는
// 인증이 없고 CORS 도 열려 있어(2026-09-10 실측) 브라우저에서도 같은 호출이 된다.
"use strict";

const { ethers } = require("ethers");

const DEFAULT_RPC = "https://rpc.ssafy-blockchain.com";
const CHAIN_ID = 31221;

/** getSeason 만 있으면 된다. 전체 ABI 를 들고 올 이유가 없다. */
const SEASON_ABI = [
  "function getSeason(uint8 styleId, uint32 seasonNo) view returns (tuple(uint8 styleId, uint32 seasonNo, uint40 startsAt, uint40 endsAt, uint32 matchCount, uint32 workCount, bytes32 datasetRoot, bytes32 eloParamsHash, bytes32 rankingHash, bytes32 voterAuditRoot, uint40 sealedAt))",
];

function createProvider(rpcUrl = DEFAULT_RPC) {
  return new ethers.JsonRpcProvider(rpcUrl, { chainId: CHAIN_ID, name: "ssafy" });
}

/**
 * 봉인값을 읽는다.
 *
 * 미봉인 시즌은 컨트랙트가 revert 하지 않고 sealedAt=0 인 빈 구조체를 준다.
 * 그대로 두면 datasetRoot 가 0x00...00 인 채로 대조에 들어가서 "불일치" 로 보인다 —
 * 원인이 "안 맞는다" 가 아니라 "아직 봉인 안 했다" 인데 말이다. 여기서 구분한다.
 */
async function readSeason({ styleId, seasonNo, rpcUrl = DEFAULT_RPC, address }) {
  if (!ethers.isAddress(address)) {
    throw new Error(`SeasonRegistry 주소가 올바르지 않다: ${address}`);
  }
  const provider = createProvider(rpcUrl);

  const code = await provider.getCode(address);
  if (code === "0x") {
    throw new Error(`${address} 에 컨트랙트가 없다. 주소가 맞는지 확인할 것`);
  }

  const registry = new ethers.Contract(address, SEASON_ABI, provider);
  const s = await registry.getSeason(styleId, seasonNo);

  if (Number(s.sealedAt) === 0) {
    const e = new Error(`스타일 ${styleId} 시즌 ${seasonNo} 은 아직 봉인되지 않았다`);
    e.notSealed = true;
    throw e;
  }

  return {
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
  };
}

module.exports = { readSeason, createProvider, DEFAULT_RPC, CHAIN_ID, SEASON_ABI };
