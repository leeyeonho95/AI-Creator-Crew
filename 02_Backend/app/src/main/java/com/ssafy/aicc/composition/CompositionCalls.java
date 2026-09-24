package com.ssafy.aicc.composition;

import java.util.function.Supplier;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * 조각 호출 공통 규칙(결정 #37 §4). 연결 실패·시간 초과·4xx·5xx·빈 응답은 모두 "응답하지 않음"(503)이다 — 조립하는 쪽이 그
 * 조각을 빼고 보여 줄지, 화면 전체를 503 으로 낼지 정한다.
 */
public final class CompositionCalls {

	private CompositionCalls() {
	}

	public static <T> T get(RestClient client, String uri, ParameterizedTypeReference<ApiResponse<T>> type,
			Object... variables) {
		return call(() -> client.get().uri(uri, variables)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.retrieve().body(type));
	}

	public static <T> T post(RestClient client, String uri, Object body,
			ParameterizedTypeReference<ApiResponse<T>> type) {
		return call(() -> client.post().uri(uri)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.body(body)
				.retrieve().body(type));
	}

	/** 보낸 칸만 바꾸는 요청. 같은 값으로 다시 보내도 결과가 같으므로 실패하면 화면이 다시 보내면 된다 */
	public static <T> T patch(RestClient client, String uri, Object body,
			ParameterizedTypeReference<ApiResponse<T>> type, Object... variables) {
		return call(() -> client.patch().uri(uri, variables)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.body(body)
				.retrieve().body(type));
	}

	private static <T> T call(Supplier<ApiResponse<T>> request) {
		try {
			ApiResponse<T> response = request.get();
			if (response == null || response.data() == null) {
				throw unavailable();
			}
			return response.data();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	public static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}
}
