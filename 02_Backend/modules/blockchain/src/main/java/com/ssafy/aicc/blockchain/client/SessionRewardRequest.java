package com.ssafy.aicc.blockchain.client;

/**
 * chain-listener의 투표 세션 보상 요청.
 *
 * @param voterAddress 보상을 받을 EVM 지갑 주소
 * @param sessionId    Spring이 발급한 공용 reward claim ID
 * @param pairCount    완료한 투표 쌍 수
 */
public record SessionRewardRequest(
		String voterAddress,
		long sessionId,
		int pairCount
) {
}
