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
				// **HTTP/1.1 로 못 박는다.** HttpClient.newBuilder() 의 기본은 HTTP_2 이고,
				// 상대가 http:// 평문이면 JDK 는 `Upgrade: h2c` 로 승격을 시도한다.
				// 05_ML 의 uvicorn 은 h11 뿐이라 승격을 모르고, 그 과정에서 본문이 어긋나
				// **헤더만 도착하고 본문은 0바이트**가 된다. multipart 처럼 Content-Length 를
				// 미리 못 박지 않는 요청에서 특히 그렇다.
				//
				// 2026-09-21 dev 에서 실제로 터졌다. FastAPI 가 image_url 을 못 받아 400 을 냈고,
				// BE 는 INVALID_REQUEST 로 재시도 없이 포기해 업로드 5건이 전부 FAILED 로 굳었다.
				// ML 쪽 로그에 남은 흔적: "Invalid HTTP request received" (남은 본문 바이트를
				// 새 요청으로 읽은 것이다).
				.version(HttpClient.Version.HTTP_1_1)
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
