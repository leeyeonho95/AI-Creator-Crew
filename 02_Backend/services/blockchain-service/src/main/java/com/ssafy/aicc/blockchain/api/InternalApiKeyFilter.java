package com.ssafy.aicc.blockchain.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ssafy.aicc.common.error.ApiErrorResponse;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

import tools.jackson.databind.ObjectMapper;

@Component
@Order(0)
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class InternalApiKeyFilter extends OncePerRequestFilter {
	private static final String API_KEY_HEADER = "X-Internal-Api-Key";

	private final byte[] expectedKey;
	private final ObjectMapper objectMapper;

	InternalApiKeyFilter(
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key,
			ObjectMapper objectMapper
	) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required when blockchain is enabled");
		}
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
		this.objectMapper = objectMapper;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getServletPath();
		return "/actuator/health".equals(path) || path.startsWith("/actuator/health/")
				|| "/actuator/info".equals(path);
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		if (hasValidKey(request)) {
			filterChain.doFilter(request, response);
			return;
		}
		reject(response);
	}

	boolean hasValidKey(HttpServletRequest request) {
		String suppliedKey = request.getHeader(API_KEY_HEADER);
		return suppliedKey != null && MessageDigest.isEqual(
				expectedKey, suppliedKey.getBytes(StandardCharsets.UTF_8));
	}

	void reject(HttpServletResponse response) throws IOException {
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setContentType("application/json");
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		objectMapper.writeValue(response.getWriter(), ApiErrorResponse.of(
				CommonErrorCode.UNAUTHENTICATED, TraceIdContext.currentOrCreate()));
	}
}
