package com.ssafy.aicc.identity.remote;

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

@Component
@ConditionalOnProperty(prefix = "aicc.sanction.remote", name = "enabled", havingValue = "true")
public class IdentitySanctionClient {
	private static final ParameterizedTypeReference<ApiResponse<EligibilityResponse>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};
	private final RestClient client;

	IdentitySanctionClient(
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
			throw new IllegalStateException("Identity sanction lookup configuration is invalid");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder().baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory).build();
	}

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
