package com.ssafy.aicc.common.security;

/**
 * 인증에 쓸 수 없는 Access Token. 인증 필터가 잡아 비로그인 요청으로 흘려보낸다.
 */
public class InvalidAccessTokenException extends RuntimeException {

	public InvalidAccessTokenException(String message) {
		super(message);
	}

	public InvalidAccessTokenException(String message, Throwable cause) {
		super(message, cause);
	}
}
