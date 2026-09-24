package com.ssafy.aicc.common.security;

/**
 * 인증된 요청마다 계정의 <b>지금</b> 상태를 Identity 정본에서 확인한다(6단계 정책 3). Access Token 은 최대 15분 살아 있어서, 정지·
 * 탈퇴 뒤에도 토큰의 {@code status} 클레임만 믿으면 그 사이 요청이 통과한다. 이 문을 거쳐야 정지가 기존 토큰에도 즉시 적용된다.
 *
 * <p>Identity 서비스 자신은 DB 에서 바로 보고, 다른 서비스와 app(MSA 스택)은 Identity 내부 API 로 묻는다.
 */
public interface AccountStatusGate {

	/**
	 * @return 활동 중이면 true. 정지·탈퇴·없는 계정이면 false
	 * @throws AccountStatusUnavailableException Identity 를 확인할 수 없다. 인증이 필요한 요청은 503 으로 답한다
	 */
	boolean isActive(long userId);

	/** 확인할 수 없음. 성공으로 처리하지 않는다 */
	final class AccountStatusUnavailableException extends RuntimeException {

		public AccountStatusUnavailableException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
