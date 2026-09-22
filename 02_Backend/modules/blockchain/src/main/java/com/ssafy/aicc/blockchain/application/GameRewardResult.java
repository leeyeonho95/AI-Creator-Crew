package com.ssafy.aicc.blockchain.application;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

/**
 * @param created    이번 호출이 요청을 새로 만들었는가. {@code false} 면 이미 있던 것을 돌려준 것이다
 * @param errorCode  마지막 제출 시도의 오류 코드. 아직 제출하지 않았으면 {@code null}
 */
public record GameRewardResult(
		Long blockchainRequestId,
		String requestId,
		BlockchainRequestStatus status,
		boolean created,
		String errorCode
) {
}
