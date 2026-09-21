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
