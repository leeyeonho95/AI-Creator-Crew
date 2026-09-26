package com.ssafy.aicc.blockchain.outbox;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WorkConfirmationRelayProperties.class)
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-confirmation.relay-enabled"}, havingValue = "true")
class WorkConfirmationRelayConfiguration {
	@Bean
	WorkConfirmationClient workConfirmationClient(WorkConfirmationRelayProperties properties) {
		if (properties.artworkBaseUrl() == null
				|| !("http".equalsIgnoreCase(properties.artworkBaseUrl().getScheme())
						|| "https".equalsIgnoreCase(properties.artworkBaseUrl().getScheme()))) {
			throw new IllegalStateException("ARTWORK_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (properties.internalApiKey() == null || properties.internalApiKey().isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for Artwork relay");
		}
		requirePositive(properties.connectTimeout(), "WORK_CONFIRMATION_CONNECT_TIMEOUT");
		requirePositive(properties.readTimeout(), "WORK_CONFIRMATION_READ_TIMEOUT");
		requirePositive(properties.fixedDelay(), "WORK_CONFIRMATION_RELAY_DELAY");
		requirePositive(properties.leaseDuration(), "WORK_CONFIRMATION_LEASE_DURATION");
		requirePositive(properties.retryDelay(), "WORK_CONFIRMATION_RETRY_DELAY");
		if (properties.leaseDuration()
				.compareTo(properties.connectTimeout().plus(properties.readTimeout())) <= 0) {
			throw new IllegalStateException(
					"WORK_CONFIRMATION_LEASE_DURATION must exceed connect plus read timeout");
		}
		if (properties.batchSize() <= 0) {
			throw new IllegalStateException("WORK_CONFIRMATION_BATCH_SIZE must be positive");
		}
		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
		factory.setReadTimeout(properties.readTimeout());
		RestClient client = RestClient.builder()
				.baseUrl(properties.artworkBaseUrl().toString())
				.defaultHeader("X-Internal-Api-Key", properties.internalApiKey())
				.requestFactory(factory)
				.build();
		return new WorkConfirmationClient(client);
	}

	private static void requirePositive(Duration value, String name) {
		if (value == null || value.isZero() || value.isNegative()) {
			throw new IllegalStateException(name + " must be positive");
		}
	}
}
