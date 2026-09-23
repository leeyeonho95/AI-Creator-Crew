package com.ssafy.aicc.common.trace;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

	public static final String TRACE_ID_HEADER = "X-Trace-Id";

	private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		String traceId = resolveTraceId(request.getHeader(TRACE_ID_HEADER));
		String previousTraceId = MDC.get(TraceIdContext.MDC_KEY);
		MDC.put(TraceIdContext.MDC_KEY, traceId);
		response.setHeader(TRACE_ID_HEADER, traceId);

		try {
			filterChain.doFilter(request, response);
		} finally {
			restorePreviousTraceId(previousTraceId);
		}
	}

	private String resolveTraceId(String requestedTraceId) {
		if (requestedTraceId != null && SAFE_TRACE_ID.matcher(requestedTraceId).matches()) {
			return requestedTraceId;
		}
		return UUID.randomUUID().toString();
	}

	private void restorePreviousTraceId(String previousTraceId) {
		if (previousTraceId == null) {
			MDC.remove(TraceIdContext.MDC_KEY);
			return;
		}
		MDC.put(TraceIdContext.MDC_KEY, previousTraceId);
	}
}
