package com.ssafy.aicc.evaluation.adapter;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;

/**
 * 제재로 보상이 막혔는지 Admin 내부 API({@code GET /internal/v1/users/{userId}/reward-eligibility})로 묻는다. 제재 데이터는
 * Admin 소유라 Evaluation 이 {@code user_sanctions} 를 읽지 않는다(상위 설계 §4.3). 전환기에는 app 이 답한다.
 *
 * <p><b>답을 못 받으면 보상하지 않는다</b> — 503 으로 올려 완료 화면이 「잠시 후 다시」를 보이고, 청구는 재전송 대기로
 * 남는다. 모르는 채로 "제재 없음"으로 보면 막힌 사람이 보상을 받는다. (4단계에 app 에서 이 모듈로 옮김 — 판정은 그대로)
 */
@Component
@ConditionalOnProperty(prefix = "aicc.sanction.remote", name = "enabled", havingValue = "true")
class RemoteSanctionRewardEligibility implements RewardEligibilityPort {

	private static final ParameterizedTypeReference<ApiResponse<EligibilityResponse>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	RemoteSanctionRewardEligibility(
			@Value("${aicc.sanction.remote.base-url}") URI baseUrl,
			@Value("${aicc.sanction.remote.internal-key:}") String key,
			@Value("${aicc.sanction.remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.sanction.remote.read-timeout:3s}") Duration readTimeout
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))
				|| key == null || key.isBlank()
				|| connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
				|| readTimeout == null || readTimeout.isNegative() || readTimeout.isZero()) {
			throw new IllegalStateException("Admin sanction lookup configuration is invalid");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder().baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory).build();
	}

	@Override
	public boolean isRewardBlocked(long userId) {
		if (userId <= 0) throw new IllegalArgumentException("userId must be positive");
		try {
			ApiResponse<EligibilityResponse> response = client.get()
					.uri("/internal/v1/users/{userId}/reward-eligibility", userId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(RESPONSE_TYPE);
			if (response == null || response.data() == null || response.data().rewardBlocked() == null) {
				throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
						"보상 자격을 확인할 수 없습니다.");
			}
			return response.data().rewardBlocked();
		} catch (RestClientException exception) {
			// A missing or stale sanction result must never be interpreted as eligible.
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"보상 자격을 확인할 수 없습니다.");
		}
	}

	private record EligibilityResponse(Boolean rewardBlocked) {
	}
}
