package com.ssafy.aicc.identity.error;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

public enum IdentityErrorCode implements ErrorCode {

	NICKNAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.");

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
