package com.ssafy.aicc.config.security;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.error.ApiErrorResponse;
import com.ssafy.aicc.common.error.ErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

@Component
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
