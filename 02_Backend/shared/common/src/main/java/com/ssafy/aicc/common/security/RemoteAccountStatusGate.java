package com.ssafy.aicc.common.security;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.error.PermanentRejections;
import com.ssafy.aicc.common.trace.TraceIdContext;

/**
 * Identity 내부 API({@code GET /internal/v1/users/{id}})로 계정 상태를 묻는다. {@code ACTIVE} 만 통과시킨다.
 *
 * <p>404 {@code USER_NOT_FOUND}(오류 코드까지 맞을 때)는 없는 계정이라 막는다. 그 밖의 실패(연결·시간 초과·5xx·경로 없는 404·키
 * 어긋남)는 확인할 수 없음이다 — 성공으로 처리하지 않고 503 으로 답하게 {@link AccountStatusUnavailableException} 을 던진다.
 * 캐시하지 않는다: 정지는 다음 요청부터 바로 적용돼야 한다.
 */
public final class RemoteAccountStatusGate implements AccountStatusGate {

	private static final ParameterizedTypeReference<Map<String, Map<String, Object>>> RESPONSE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	public RemoteAccountStatusGate(String baseUrl, String internalKey, Duration connectTimeout, Duration readTimeout) {
		URI uri = baseUrl == null || baseUrl.isBlank() ? null : URI.create(baseUrl);
		if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalStateException("IDENTITY_SERVICE_BASE_URL must be an HTTP(S) URL for the account status gate");
		}
		if (internalKey == null || internalKey.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the account status gate");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder()
				.baseUrl(uri.toString())
				.defaultHeader("X-Internal-Api-Key", internalKey)
				.requestFactory(factory)
				.build();
	}

	@Override
	public boolean isActive(long userId) {
		try {
			Map<String, Map<String, Object>> body = client.get().uri("/internal/v1/users/{id}", userId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(RESPONSE);
			Object status = body == null || body.get("data") == null ? null : body.get("data").get("status");
			if (status == null) {
				throw new AccountStatusUnavailableException("identity returned no status", null);
			}
			return "ACTIVE".equals(status);
		} catch (RestClientResponseException rejected) {
			if (rejected.getStatusCode().value() == 404 && "USER_NOT_FOUND".equals(PermanentRejections.code(rejected))) {
				return false;
			}
			throw new AccountStatusUnavailableException("identity rejected the status lookup", rejected);
		} catch (RestClientException failure) {
			throw new AccountStatusUnavailableException("identity is unreachable", failure);
		}
	}
}
