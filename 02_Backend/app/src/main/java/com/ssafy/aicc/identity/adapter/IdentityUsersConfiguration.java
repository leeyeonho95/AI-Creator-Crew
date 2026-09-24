package com.ssafy.aicc.identity.adapter;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.error.PermanentRejections;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.service.IdentityUsers;

/** {@link IdentityUsers} 의 두 구현. {@code aicc.identity.remote.enabled} 가 고른다 */
@Configuration
class IdentityUsersConfiguration {

	@Bean
	@ConditionalOnProperty(prefix = "aicc.identity.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
	IdentityUsers localIdentityUsers(CurrentUserQueryService users) {
		return new IdentityUsers() {
			@Override
			public CurrentUserResult findActiveUser(long userId) {
				return users.findActiveUser(userId);
			}

			@Override
			public Optional<CurrentUserResult> findUser(long userId) {
				return users.findUser(userId);
			}
		};
	}

	@Bean
	@ConditionalOnProperty(prefix = "aicc.identity.remote", name = "enabled", havingValue = "true")
	IdentityUsers remoteIdentityUsers(
			@Value("${aicc.identity.remote.base-url}") String baseUrl,
			@Value("${aicc.identity.remote.internal-key}") String internalKey,
			@Value("${aicc.identity.remote.connect-timeout:1s}") Duration connectTimeout,
			@Value("${aicc.identity.remote.read-timeout:2s}") Duration readTimeout
	) {
		return new RemoteIdentityUsers(baseUrl, internalKey, connectTimeout, readTimeout);
	}

	/**
	 * Identity 내부 API 로 읽는다. 404 {@code USER_NOT_FOUND}(오류 코드까지 맞을 때)만 "없는 사용자"로 읽고, 그 밖의 실패는 503 이다.
	 */
	static final class RemoteIdentityUsers implements IdentityUsers {

		private static final ParameterizedTypeReference<Map<String, Map<String, Object>>> RESPONSE =
				new ParameterizedTypeReference<>() {};

		private final RestClient client;

		RemoteIdentityUsers(String baseUrl, String internalKey, Duration connectTimeout, Duration readTimeout) {
			URI uri = baseUrl == null || baseUrl.isBlank() ? null : URI.create(baseUrl);
			if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
				throw new IllegalStateException("IDENTITY_SERVICE_BASE_URL must be an HTTP(S) URL");
			}
			if (internalKey == null || internalKey.isBlank()) {
				throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for identity lookups");
			}
			JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
					HttpClient.newBuilder().connectTimeout(connectTimeout).build());
			factory.setReadTimeout(readTimeout);
			this.client = RestClient.builder().baseUrl(uri.toString())
					.defaultHeader("X-Internal-Api-Key", internalKey).requestFactory(factory).build();
		}

		@Override
		public CurrentUserResult findActiveUser(long userId) {
			CurrentUserResult user = findUser(userId)
					.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
			if (user.status() != UserStatus.ACTIVE) {
				throw new BusinessException(CommonErrorCode.FORBIDDEN);
			}
			return user;
		}

		@Override
		public Optional<CurrentUserResult> findUser(long userId) {
			try {
				Map<String, Map<String, Object>> body = client.get().uri("/internal/v1/users/{id}", userId)
						.header("X-Trace-Id", TraceIdContext.currentOrCreate())
						.retrieve().body(RESPONSE);
				Map<String, Object> data = body == null ? null : body.get("data");
				if (data == null || data.get("status") == null) {
					throw unavailable();
				}
				return Optional.of(new CurrentUserResult(
						Long.valueOf(String.valueOf(data.get("userId"))),
						(String) data.get("nickname"),
						(String) data.get("handle"),
						UserRole.valueOf(String.valueOf(data.get("role"))),
						UserStatus.valueOf(String.valueOf(data.get("status"))),
						(String) data.get("walletAddress")));
			} catch (RestClientResponseException rejected) {
				if (rejected.getStatusCode().value() == 404 && "USER_NOT_FOUND".equals(PermanentRejections.code(rejected))) {
					return Optional.empty();
				}
				throw unavailable();
			} catch (RestClientException failure) {
				throw unavailable();
			}
		}

		private static BusinessException unavailable() {
			return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 계정 정보를 확인할 수 없습니다.");
		}
	}
}
