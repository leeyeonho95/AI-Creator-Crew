package com.ssafy.aicc.common.error;

import java.util.List;

public record ApiErrorResponse(
		String code,
		String message,
		String traceId,
		List<FieldViolation> fields,
		ErrorDetails details
) {

	public ApiErrorResponse {
		fields = List.copyOf(fields);
	}

	public static ApiErrorResponse of(ErrorCode errorCode, String traceId) {
		return of(errorCode, errorCode.message(), traceId, List.of(), null);
	}

	public static ApiErrorResponse of(ErrorCode errorCode, String message, String traceId) {
		return of(errorCode, message, traceId, List.of(), null);
	}

	public static ApiErrorResponse of(
			ErrorCode errorCode,
			String message,
			String traceId,
			List<FieldViolation> fields,
			ErrorDetails details
	) {
		return new ApiErrorResponse(errorCode.code(), message, traceId, fields, details);
	}
}
