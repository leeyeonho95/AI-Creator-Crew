package com.ssafy.aicc.common.error;

import java.util.Objects;

public class BusinessException extends RuntimeException {

	private final ErrorCode errorCode;
	private final ErrorDetails details;

	public BusinessException(ErrorCode errorCode) {
		this(errorCode, errorCode.message(), null);
	}

	public BusinessException(ErrorCode errorCode, String message) {
		this(errorCode, message, null);
	}

	public BusinessException(ErrorCode errorCode, ErrorDetails details) {
		this(errorCode, errorCode.message(), details);
	}

	public BusinessException(ErrorCode errorCode, String message, ErrorDetails details) {
		super(message == null ? Objects.requireNonNull(errorCode).message() : message);
		this.errorCode = errorCode;
		this.details = details;
	}

	public ErrorCode errorCode() {
		return errorCode;
	}

	public ErrorDetails details() {
		return details;
	}
}
