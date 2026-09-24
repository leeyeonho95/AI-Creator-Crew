package com.ssafy.aicc.common.security;

import java.io.IOException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import com.ssafy.aicc.common.error.CommonErrorCode;

public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final SecurityErrorResponseWriter responseWriter;

	public RestAuthenticationEntryPoint(SecurityErrorResponseWriter responseWriter) {
		this.responseWriter = responseWriter;
	}

	@Override
	public void commence(
			HttpServletRequest request,
			HttpServletResponse response,
			AuthenticationException authenticationException
	) throws IOException, ServletException {
		// 계정 상태를 확인하지 못해 인증하지 않은 요청은 성공도 401 도 아니다 — 확인할 수 없으니 503 이다(6단계 정책 3)
		if (Boolean.TRUE.equals(request.getAttribute(AccessTokenCookieAuthenticationFilter.ACCOUNT_STATUS_UNAVAILABLE))) {
			responseWriter.write(response, CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
			return;
		}
		responseWriter.write(response, CommonErrorCode.UNAUTHENTICATED);
	}
}
