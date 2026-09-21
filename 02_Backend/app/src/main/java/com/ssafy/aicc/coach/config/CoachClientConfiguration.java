package com.ssafy.aicc.coach.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * AI 가이드 프록시가 쓰는 HTTP 클라이언트 둘.
 *
 * <p>같은 서버를 부르지만 시간 제한이 다르다({@link CoachProperties}). RestClient 는 읽기
 * 제한을 요청 팩토리에 걸기 때문에, 값이 다르면 클라이언트를 따로 만들어야 한다.
 *
 * <p><b>{@code aicc.ai.enabled} 에 묶지 않는다.</b> 태깅을 끈 환경에서도 가이드는 써야 한다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CoachProperties.class)
public class CoachClientConfiguration {

	public static final String COACH_REST_CLIENT = "coachRestClient";
	public static final String COACH_LLM_REST_CLIENT = "coachLlmRestClient";

	@Bean(COACH_REST_CLIENT)
	RestClient coachRestClient(CoachProperties properties) {
		return build(properties, properties.readTimeout(), "COACH_READ_TIMEOUT");
	}

	@Bean(COACH_LLM_REST_CLIENT)
	RestClient coachLlmRestClient(CoachProperties properties) {
		return build(properties, properties.llmReadTimeout(), "COACH_LLM_READ_TIMEOUT");
	}

	private static RestClient build(CoachProperties properties, Duration readTimeout, String timeoutName) {
		validateHttpUri(properties.baseUrl());
		validatePositiveDuration(properties.connectTimeout(), "COACH_CONNECT_TIMEOUT");
		validatePositiveDuration(readTimeout, timeoutName);

		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(readTimeout);

		return RestClient.builder()
				.baseUrl(properties.baseUrl().toString())
				.requestFactory(requestFactory)
				.build();
	}

	private static void validateHttpUri(URI uri) {
		if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalStateException("COACH_BASE_URL(또는 ML_BASE_URL) must be an HTTP(S) URI");
		}
	}

	private static void validatePositiveDuration(Duration duration, String propertyName) {
		if (duration == null || duration.isZero() || duration.isNegative()) {
			throw new IllegalStateException(propertyName + " must be greater than zero");
		}
	}
}
