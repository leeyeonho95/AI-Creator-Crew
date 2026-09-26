package com.ssafy.aicc.identity.error;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

public enum IdentityErrorCode implements ErrorCode {

	NICKNAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
	// 내부 API 의 "그 사용자가 없다". 경로가 없어서 나는 404(RESOURCE_NOT_FOUND)와 부른 쪽이 구분하게 따로 둔다
	USER_NOT_FOUND(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."),
	HANDLE_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다."),
	// 관리자는 자기 자신에게 어떤 제재 단계(NORMAL 포함)도 정할 수 없다 — 스스로 보상을 막거나 정지를 푸는 일을 막는다
	SELF_SANCTION_FORBIDDEN(HttpStatus.FORBIDDEN, "자기 자신에게는 제재를 적용할 수 없습니다."),
	// 아이디가 틀렸는지 비밀번호가 틀렸는지 구분해 주지 않는다. 구분해 주면 가입 여부를 물어보는
	// 도구가 된다.
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 맞지 않습니다."),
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
