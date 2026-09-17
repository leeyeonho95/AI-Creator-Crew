package com.ssafy.aicc.blockchain.client;

public class ChainListenerException extends RuntimeException {

	private final ChainListenerFailure failure;
	private final Integer httpStatus;
	private final String externalCode;

	public ChainListenerException(
			ChainListenerFailure failure,
			Integer httpStatus,
			String externalCode,
			Throwable cause
	) {
		super("Chain listener request failed: " + failure, cause);
		this.failure = failure;
		this.httpStatus = httpStatus;
		this.externalCode = externalCode;
	}

	public ChainListenerFailure failure() {
		return failure;
	}

	public Integer httpStatus() {
		return httpStatus;
	}

	public String externalCode() {
		return externalCode;
	}
}
