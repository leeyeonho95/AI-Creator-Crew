package com.ssafy.aicc.mentoring.port;

/**
 * 멘토링 요청을 세울 때 계정 상태·지갑을 정본(Identity)에서 확인한다. 예치 영수증과 맞춰 보는 자리라 읽기 모델이 아니라 정본을 본다.
 * app 단독이면 같은 프로세스의 Identity, mentoring-service 면 Identity 내부 API 다.
 */
public interface MentoringAccounts {

	/**
	 * @throws com.ssafy.aicc.common.error.BusinessException 없는 사용자 401 {@code UNAUTHENTICATED}, 활동 중이 아니면 403
	 *                                                       {@code FORBIDDEN}, Identity 가 응답하지 않으면 503
	 */
	Account findActive(long userId);

	/** @param walletAddress 연결하지 않았으면 null */
	record Account(long userId, String walletAddress) {
	}
}
