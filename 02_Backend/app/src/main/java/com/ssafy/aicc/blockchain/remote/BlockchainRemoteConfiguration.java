package com.ssafy.aicc.blockchain.remote;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BlockchainRemoteProperties.class)
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "true")
class BlockchainRemoteConfiguration {

	@Bean
	BlockchainRemoteClient blockchainRemoteClient(
			BlockchainRemoteProperties properties,
			@Value("${aicc.blockchain.enabled:false}") boolean localEnabled
	) {
		if (localEnabled) {
			throw new IllegalStateException(
					"BLOCKCHAIN_ENABLED and BLOCKCHAIN_REMOTE_ENABLED must not both be true");
		}
		if (properties.baseUrl() == null
				|| !("http".equalsIgnoreCase(properties.baseUrl().getScheme())
						|| "https".equalsIgnoreCase(properties.baseUrl().getScheme()))) {
			throw new IllegalStateException("BLOCKCHAIN_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (properties.internalKey() == null || properties.internalKey().isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required in remote blockchain mode");
		}
		requirePositive(properties.connectTimeout(), "BLOCKCHAIN_SERVICE_CONNECT_TIMEOUT");
		requirePositive(properties.readTimeout(), "BLOCKCHAIN_SERVICE_READ_TIMEOUT");

		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
		factory.setReadTimeout(properties.readTimeout());
		RestClient restClient = RestClient.builder()
				.baseUrl(properties.baseUrl().toString())
				.defaultHeader("X-Internal-Api-Key", properties.internalKey())
				.requestFactory(factory)
				.build();
		return new BlockchainRemoteClient(restClient);
	}

	private static void requirePositive(Duration duration, String name) {
		if (duration == null || duration.isZero() || duration.isNegative()) {
			throw new IllegalStateException(name + " must be greater than zero");
		}
	}
}
