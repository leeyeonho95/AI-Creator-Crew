package com.ssafy.aicc.common.security;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.error.ApiErrorResponse;
import com.ssafy.aicc.common.error.ErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * Spring Security 가 컨트롤러 밖에서 거절한 요청을 공통 오류 형식으로 쓴다.
 *
 * <p>{@code @Component} 가 아니다. 이 패키지는 서비스마다 component scan 에 걸리는데,
 * 보안 설정이 없는 서비스에서도 빈이 되면 안 된다. 쓰는 서비스가 직접 등록한다.
 */
public class SecurityErrorResponseWriter {

	private final ObjectMapper objectMapper;

	public SecurityErrorResponseWriter(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public void write(HttpServletResponse response, ErrorCode errorCode) throws IOException {
		response.setStatus(errorCode.status().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		objectMapper.writeValue(
				response.getOutputStream(),
				ApiErrorResponse.of(errorCode, TraceIdContext.currentOrCreate())
		);
	}
}
