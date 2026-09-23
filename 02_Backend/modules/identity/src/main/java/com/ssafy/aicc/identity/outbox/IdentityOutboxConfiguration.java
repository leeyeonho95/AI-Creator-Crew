package com.ssafy.aicc.identity.outbox;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * 설정 바인딩은 늘 연다 — 지갑 연결 쪽이 {@code walletLinkedEnabled} 를 읽는다.
 * 전달 worker 는 {@code relayEnabled=true} 인 실행 파일에서만 만든다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityOutboxProperties.class)
public class IdentityOutboxConfiguration {

	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnProperty(prefix = "aicc.identity.outbox", name = "relay-enabled", havingValue = "true")
	static class RelayConfiguration {

		@Bean
		WalletLinkedRelay walletLinkedRelay(
				IdentityOutbox outbox,
				IdentityOutboxProperties properties,
				ObjectMapper objectMapper
		) {
			validate(properties);
			HttpClient httpClient = HttpClient.newBuilder()
					.connectTimeout(properties.connectTimeout())
					.build();
			JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
			factory.setReadTimeout(properties.readTimeout());
			RestClient restClient = RestClient.builder()
					.baseUrl(properties.blockchainBaseUrl().toString())
					.defaultHeader("X-Internal-Api-Key", properties.internalApiKey())
					.requestFactory(factory)
					.build();
			return new WalletLinkedRelay(outbox, new SignupRewardClient(restClient, objectMapper), properties);
		}

		private static void validate(IdentityOutboxProperties properties) {
			if (properties.blockchainBaseUrl() == null
					|| !("http".equalsIgnoreCase(properties.blockchainBaseUrl().getScheme())
							|| "https".equalsIgnoreCase(properties.blockchainBaseUrl().getScheme()))) {
				throw new IllegalStateException("BLOCKCHAIN_SERVICE_BASE_URL must be an HTTP(S) URL");
			}
			if (properties.internalApiKey() == null || properties.internalApiKey().isBlank()) {
				throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the identity outbox relay");
			}
			requirePositive(properties.connectTimeout(), "BLOCKCHAIN_SERVICE_CONNECT_TIMEOUT");
			requirePositive(properties.readTimeout(), "BLOCKCHAIN_SERVICE_READ_TIMEOUT");
			requirePositive(properties.fixedDelay(), "IDENTITY_OUTBOX_RELAY_DELAY");
			requirePositive(properties.leaseDuration(), "IDENTITY_OUTBOX_LEASE_DURATION");
			requirePositive(properties.retryBaseDelay(), "IDENTITY_OUTBOX_RETRY_BASE_DELAY");
			requirePositive(properties.retryMaxDelay(), "IDENTITY_OUTBOX_RETRY_MAX_DELAY");
			if (properties.leaseDuration().compareTo(properties.connectTimeout().plus(properties.readTimeout())) <= 0) {
				throw new IllegalStateException("IDENTITY_OUTBOX_LEASE_DURATION must exceed connect plus read timeout");
			}
			if (properties.retryMaxDelay().compareTo(properties.retryBaseDelay()) < 0) {
				throw new IllegalStateException("IDENTITY_OUTBOX_RETRY_MAX_DELAY must not be shorter than the base delay");
			}
			if (properties.batchSize() <= 0) {
				throw new IllegalStateException("IDENTITY_OUTBOX_BATCH_SIZE must be positive");
			}
		}

		private static void requirePositive(Duration value, String name) {
			if (value == null || value.isZero() || value.isNegative()) {
				throw new IllegalStateException(name + " must be positive");
			}
		}
	}
}
