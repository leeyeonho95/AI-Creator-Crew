package com.ssafy.aicc.identity.adapter;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.error.ErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.identity.application.UserPreferenceService.PreferencePatch;
import com.ssafy.aicc.identity.application.UserPreferenceService.Preferences;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.service.IdentityPreferences;

/**
 * MSA 스택의 app 이 Identity 계정 칸을 내부 API 로 읽고 쓴다(결정 #32).
 *
 * <p>사용자 입력 오류만 그대로 넘긴다 — 400 {@code VALIDATION_FAILED}(닉네임 규칙·값), 409
 * {@code NICKNAME_ALREADY_EXISTS}, 403 {@code FORBIDDEN}(비활성 계정), 404 {@code USER_NOT_FOUND}(없는 사용자 → 화면에는
 * {@code RESOURCE_NOT_FOUND}). 본문의 {@code code} 와 상태가 둘 다 맞아야 한다.
 * 그 밖(연결 실패·시간 초과·5xx·경로 없음 404·키 어긋남 401)은 503 이다. 쓰기는 "이 값으로" 라서 다시 보내도 같다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.identity.preferences.remote", name = "enabled", havingValue = "true")
class RemoteIdentityPreferences implements IdentityPreferences {

	private static final ParameterizedTypeReference<ApiResponse<Preferences>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;
	private final ObjectMapper objectMapper;

	RemoteIdentityPreferences(
			@Value("${aicc.identity.preferences.remote.base-url}") URI baseUrl,
			@Value("${aicc.identity.preferences.remote.internal-key:}") String key,
			@Value("${aicc.identity.preferences.remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.identity.preferences.remote.read-timeout:5s}") Duration readTimeout,
			ObjectMapper objectMapper
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException("IDENTITY_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for identity preferences");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder()
				.baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
		this.objectMapper = objectMapper;
	}

	@Override
	public Preferences find(long userId) {
		return call(() -> client.get().uri("/internal/v1/users/{id}/preferences", userId)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.retrieve().body(RESPONSE_TYPE));
	}

	@Override
	public void update(long userId, String nickname, PreferencePatch patch) {
		Map<String, Object> body = new HashMap<>();
		if (nickname != null && !nickname.isBlank()) {
			body.put("nickname", nickname);
		}
		put(body, "publicProfile", patch.publicProfile());
		put(body, "rankVisible", patch.rankVisible());
		put(body, "promptDefault", patch.promptDefault());
		put(body, "notifyMentoringRequest", patch.notifyMentoringRequest());
		put(body, "notifyMentoringAnswer", patch.notifyMentoringAnswer());
		put(body, "notifyTierChange", patch.notifyTierChange());
		put(body, "notifyWeeklyDigest", patch.notifyWeeklyDigest());
		call(() -> client.patch().uri("/internal/v1/users/{id}/preferences", userId)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.body(body).retrieve().body(RESPONSE_TYPE));
	}

	@Override
	public void changeProfileImage(long userId, String objectKey) {
		Map<String, Object> body = new HashMap<>();
		body.put("objectKey", objectKey);
		call(() -> client.put().uri("/internal/v1/users/{id}/profile-image", userId)
				.header("X-Trace-Id", TraceIdContext.currentOrCreate())
				.body(body).retrieve().body(RESPONSE_TYPE));
	}

	private Preferences call(java.util.function.Supplier<ApiResponse<Preferences>> request) {
		try {
			ApiResponse<Preferences> response = request.get();
			if (response == null || response.data() == null) {
				throw unavailable();
			}
			return response.data();
		} catch (RestClientResponseException rejected) {
			throw clientError(rejected);
		} catch (RestClientException exception) {
			throw unavailable();
		}
	}

	private BusinessException clientError(RestClientResponseException rejected) {
		String code;
		String message = null;
		try {
			JsonNode body = objectMapper.readTree(rejected.getResponseBodyAsString());
			code = body.path("code").asString(null);
			message = body.path("message").asString(null);
		} catch (RuntimeException unreadable) {
			code = null;
		}
		ErrorCode passed = switch (code == null ? "" : code) {
			case "VALIDATION_FAILED" -> CommonErrorCode.VALIDATION_FAILED;
			// 없는 사용자는 Identity 가 USER_NOT_FOUND 로 답한다. RESOURCE_NOT_FOUND 는 경로 없음(설정 어긋남)이라 503 이다
			case "USER_NOT_FOUND" -> CommonErrorCode.RESOURCE_NOT_FOUND;
			// 비활성 사용자의 닉네임 변경(NicknameUpdateTransaction). 같은 프로세스 때와 같은 403
			case "FORBIDDEN" -> CommonErrorCode.FORBIDDEN;
			case "NICKNAME_ALREADY_EXISTS" -> IdentityErrorCode.NICKNAME_ALREADY_EXISTS;
			default -> null;
		};
		if (passed == null || passed.status().value() != rejected.getStatusCode().value()) {
			return unavailable();
		}
		return message == null ? new BusinessException(passed) : new BusinessException(passed, message);
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 계정 설정을 처리할 수 없습니다.");
	}

	private static void put(Map<String, Object> body, String key, Object value) {
		if (value != null) {
			body.put(key, value);
		}
	}
}
