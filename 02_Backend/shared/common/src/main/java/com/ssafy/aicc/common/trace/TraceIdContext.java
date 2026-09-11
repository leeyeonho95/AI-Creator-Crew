package com.ssafy.aicc.common.trace;

import java.util.UUID;

import org.slf4j.MDC;

public final class TraceIdContext {

	public static final String MDC_KEY = "traceId";

	private TraceIdContext() {
	}

	public static String currentOrCreate() {
		String traceId = MDC.get(MDC_KEY);
		return traceId == null ? UUID.randomUUID().toString() : traceId;
	}
}
