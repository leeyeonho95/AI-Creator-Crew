package com.ssafy.aicc.blockchain.api;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

enum BlockchainInternalErrorCode implements ErrorCode {
	IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "같은 업무 식별자에 다른 요청 값이 전달되었습니다.");

	private final HttpStatus status;
	private final String message;

	BlockchainInternalErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public String code() {
		return "BLOCKCHAIN_" + name();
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
