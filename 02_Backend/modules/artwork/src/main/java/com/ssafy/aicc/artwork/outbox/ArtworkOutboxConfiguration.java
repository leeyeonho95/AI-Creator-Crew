package com.ssafy.aicc.artwork.outbox;

import java.net.http.HttpClient;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.artwork.LocalArtworkEventSink;

/** 작품 이벤트 relay. {@code aicc.artwork.outbox.relay-enabled=true} 인 실행 파일에서만 만든다 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ArtworkOutboxProperties.class)
public class ArtworkOutboxConfiguration {

	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnProperty(prefix = "aicc.artwork.outbox", name = "relay-enabled", havingValue = "true")
	static class RelayConfiguration {

		@Bean
		ArtworkEventRelay artworkEventRelay(
				ArtworkOutbox outbox,
				ArtworkOutboxProperties properties,
				ObjectMapper objectMapper,
				ObjectProvider<LocalArtworkEventSink> localSinks,
				TransactionTemplate transaction
		) {
			requirePositive(properties);
			if (!properties.remote()) {
				List<LocalArtworkEventSink> sinks = localSinks.orderedStream().toList();
				if (sinks.isEmpty()) {
					// 받는 쪽이 없는데 켜면 이벤트가 모두 DELIVERED 로 닫혀 사라진다. 기동을 멈춘다
					throw new IllegalStateException(
							"ARTWORK_OUTBOX_RELAY_ENABLED=true needs ARTWORK_EVENT_CONSUMER_BASE_URL or a local read model");
				}
				return new ArtworkEventRelay(outbox, properties, objectMapper, null, sinks, transaction);
			}
			String scheme = properties.consumerBaseUrl().getScheme();
			if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
				throw new IllegalStateException("ARTWORK_EVENT_CONSUMER_BASE_URL must be an HTTP(S) URL");
			}
			if (properties.internalApiKey() == null || properties.internalApiKey().isBlank()) {
				throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the artwork event relay");
			}
			if (properties.leaseDuration().compareTo(properties.connectTimeout().plus(properties.readTimeout())) <= 0) {
				throw new IllegalStateException("ARTWORK_OUTBOX_LEASE_DURATION must exceed connect plus read timeout");
			}
			JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
					HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build());
			factory.setReadTimeout(properties.readTimeout());
			RestClient client = RestClient.builder()
					.baseUrl(properties.consumerBaseUrl().toString())
					.defaultHeader("X-Internal-Api-Key", properties.internalApiKey())
					.requestFactory(factory)
					.build();
			return new ArtworkEventRelay(outbox, properties, objectMapper, client, List.of(), transaction);
		}

		private static void requirePositive(ArtworkOutboxProperties properties) {
			if (properties.retryMaxDelay().compareTo(properties.retryBaseDelay()) < 0) {
				throw new IllegalStateException("ARTWORK_OUTBOX_RETRY_MAX_DELAY must not be shorter than the base delay");
			}
			for (java.time.Duration value : List.of(properties.connectTimeout(), properties.readTimeout(),
					properties.fixedDelay(), properties.leaseDuration(), properties.retryBaseDelay())) {
				if (value.isZero() || value.isNegative()) {
					throw new IllegalStateException("artwork outbox durations must be positive");
				}
			}
		}
	}
}
