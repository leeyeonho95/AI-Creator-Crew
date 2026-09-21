package com.ssafy.aicc.artwork.client;

public class AiAnalysisClientException extends RuntimeException {

	private final AiAnalysisFailure failure;
	private final Integer httpStatus;

	public AiAnalysisClientException(AiAnalysisFailure failure, Integer httpStatus, Throwable cause) {
		super("AI analysis request failed: " + failure, cause);
		this.failure = failure;
		this.httpStatus = httpStatus;
	}

	public AiAnalysisFailure failure() {
		return failure;
	}

	public Integer httpStatus() {
		return httpStatus;
	}
}
