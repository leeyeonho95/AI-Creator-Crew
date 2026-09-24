package com.ssafy.aicc.admin.adapter;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.admin.service.IdentitySanctions;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/**
 * MSA 스택의 app 이 제재를 Identity 내부 API({@code POST /internal/v1/users/{id}/sanctions})로 건다(결정 #35).
 *
 * <p>없는 사용자(404 {@code USER_NOT_FOUND})와 입력 오류(400 {@code VALIDATION_FAILED})만 그대로 넘긴다. 그 밖(연결
 * 실패·시간 초과·5xx·경로 없음·키 어긋남)은 503 이다 — 관리자가 다시 누르면 된다. "이 단계로 정한다"는 요청이라 다시 보내도
 * 결과가 같다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.identity.sanctions.remote", name = "enabled", havingValue = "true")
class RemoteIdentitySanctions implements IdentitySanctions {

	private final RestClient client;

	RemoteIdentitySanctions(
			@Value("${aicc.identity.sanctions.remote.base-url}") URI baseUrl,
			@Value("${aicc.identity.sanctions.remote.internal-key:}") String key,
			@Value("${aicc.identity.sanctions.remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.identity.sanctions.remote.read-timeout:5s}") Duration readTimeout
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException("IDENTITY_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for identity sanctions");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder()
				.baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
	}

	@Override
	public void apply(long userId, UserSanctionStatus status, String note, long adminId) {
		Map<String, Object> body = new HashMap<>();
		body.put("status", status.name());
		body.put("note", note);
		body.put("decidedBy", adminId);
		try {
			client.post()
					.uri("/internal/v1/users/{id}/sanctions", userId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(body)
					.retrieve()
					.toBodilessEntity();
		} catch (RestClientResponseException rejected) {
			String error = rejected.getResponseBodyAsString().replace(" ", "");
			int code = rejected.getStatusCode().value();
			if (code == 404 && error.contains("\"code\":\"USER_NOT_FOUND\"")) {
				throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
			}
			if (code == 400 && error.contains("\"code\":\"VALIDATION_FAILED\"")) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			if (code == 403 && error.contains("\"code\":\"SELF_SANCTION_FORBIDDEN\"")) {
				throw new BusinessException(IdentityErrorCode.SELF_SANCTION_FORBIDDEN);
			}
			throw unavailable();
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 제재를 처리할 수 없습니다.");
	}
}
