package com.ssafy.aicc.artwork.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiAnalysisProperties.class)
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
public class AiAnalysisClientConfiguration {

	public static final String AI_ANALYSIS_REST_CLIENT = "aiAnalysisRestClient";

	@Bean(AI_ANALYSIS_REST_CLIENT)
	RestClient aiAnalysisRestClient(AiAnalysisProperties properties, Environment environment) {
		validate(properties, environment);

		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(properties.readTimeout());

		return RestClient.builder()
				.baseUrl(properties.baseUrl().toString())
				.requestFactory(requestFactory)
				.build();
	}

	private static void validate(AiAnalysisProperties properties, Environment environment) {
		validateHttpUri(properties.baseUrl(), "ML_BASE_URL");
		if (properties.internalKey() == null || properties.internalKey().isBlank()) {
			throw new IllegalStateException(
					"ML_INTERNAL_KEY or fallback INTERNAL_KEY is required when AI analysis is enabled");
		}
		validatePositiveDuration(properties.connectTimeout(), "ML_CONNECT_TIMEOUT");
		validatePositiveDuration(properties.readTimeout(), "ML_READ_TIMEOUT");
		if (properties.vocabulary() == null) {
			throw new IllegalStateException("AI vocabulary configuration is required");
		}
		validatePositiveDuration(properties.vocabulary().syncDelay(), "AI_VOCABULARY_SYNC_DELAY");
		validatePositiveDuration(properties.vocabulary().initialDelay(), "AI_VOCABULARY_INITIAL_DELAY");
		if (properties.allowMockResults() && !environment.acceptsProfiles(Profiles.of("local"))) {
			throw new IllegalStateException("ML_ALLOW_MOCK_RESULTS can only be enabled with the local profile");
		}
	}

	private static void validateHttpUri(URI uri, String propertyName) {
		if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalStateException(propertyName + " must be an HTTP(S) URI");
		}
	}

	private static void validatePositiveDuration(Duration duration, String propertyName) {
		if (duration == null || duration.isZero() || duration.isNegative()) {
			throw new IllegalStateException(propertyName + " must be greater than zero");
		}
	}
}
