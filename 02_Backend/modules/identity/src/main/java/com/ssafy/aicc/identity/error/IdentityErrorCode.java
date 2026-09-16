package com.ssafy.aicc.identity.error;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

public enum IdentityErrorCode implements ErrorCode {

	NICKNAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
	WALLET_ALREADY_LINKED(HttpStatus.CONFLICT, "이미 다른 계정에 연결된 지갑입니다."),
	WALLET_MISMATCH(HttpStatus.CONFLICT, "현재 계정에 다른 지갑이 연결되어 있습니다."),
	INVALID_OAUTH_STATE(HttpStatus.BAD_REQUEST, "유효하지 않은 로그인 요청입니다."),
	SSAFY_AUTHENTICATION_FAILED(HttpStatus.UNAUTHORIZED, "SSAFY 인증에 실패했습니다."),
	GOOGLE_AUTHENTICATION_FAILED(HttpStatus.UNAUTHORIZED, "Google 인증에 실패했습니다."),
	KAKAO_AUTHENTICATION_FAILED(HttpStatus.UNAUTHORIZED, "Kakao 인증에 실패했습니다.");

	private final HttpStatus status;
	private final String message;

	IdentityErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public HttpStatus status() {
		return status;
	}

	@Override
	public String message() {
		return message;
	}
}
