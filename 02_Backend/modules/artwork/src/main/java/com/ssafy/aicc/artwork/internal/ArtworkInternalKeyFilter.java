package com.ssafy.aicc.artwork.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ssafy.aicc.common.error.ApiErrorResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

import tools.jackson.databind.ObjectMapper;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@ConditionalOnProperty(prefix = "aicc.work-confirmation.receiver", name = "enabled", havingValue = "true")
class ArtworkInternalKeyFilter extends OncePerRequestFilter {
	private final byte[] expectedKey;
	private final ObjectMapper mapper;

	ArtworkInternalKeyFilter(@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key, ObjectMapper mapper) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for Artwork receiver");
		}
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
		this.mapper = mapper;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !request.getRequestURI().startsWith("/internal/");
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request, HttpServletResponse response, FilterChain chain
	) throws ServletException, IOException {
		String key = request.getHeader("X-Internal-Api-Key");
		if (valid(key)) {
			chain.doFilter(request, response);
			return;
		}
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setContentType("application/json");
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		mapper.writeValue(response.getWriter(), ApiErrorResponse.of(
				CommonErrorCode.UNAUTHENTICATED, TraceIdContext.currentOrCreate()));
	}

	void requireKey(String key) {
		if (!valid(key)) throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
	}

	private boolean valid(String key) {
		return key != null && MessageDigest.isEqual(
				expectedKey, key.getBytes(StandardCharsets.UTF_8));
	}
}
