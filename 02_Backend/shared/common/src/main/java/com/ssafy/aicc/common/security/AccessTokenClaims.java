package com.ssafy.aicc.common.security;

/**
 * Access Token 의 클레임 계약. 발급하는 Identity 와 검증하는 모든 서비스가 같은 이름을 쓴다.
 *
 * <p>Refresh Token 전용 값(`refresh`, `remember_me`)은 여기 두지 않는다. Refresh Token 은
 * Identity 만 읽는다.
 */
public final class AccessTokenClaims {

	public static final String TOKEN_TYPE = "token_type";
	public static final String ACCESS = "access";
	public static final String SESSION_ID = "sid";
	public static final String ROLE = "role";
	public static final String STATUS = "status";

	/** 이 상태의 토큰만 인증에 쓴다. Identity 는 활성 사용자에게만 토큰을 발급한다 */
	public static final String ACTIVE_STATUS = "ACTIVE";

	private AccessTokenClaims() {
	}
}
