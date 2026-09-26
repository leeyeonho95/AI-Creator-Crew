package com.ssafy.aicc.composition;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 서버 측 조립(결정 #37)이 조각을 받는 다섯 서비스(Identity·Artwork·Evaluation·Studio·Mentoring)의 HTTP 클라이언트. MSA 스택의 app 에서만 켠다
 * ({@code aicc.composition.remote.enabled}). 조각 호출은 짧은 시간 제한을 쓴다 — 한 조각이 느려도 화면 전체가 오래 기다리지 않게 한다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
public class CompositionRemoteClients {

	private final RestClient identity;
	private final RestClient artwork;
	private final RestClient evaluation;
	private final RestClient studio;
	private final RestClient mentoring;

	CompositionRemoteClients(
			@Value("${aicc.composition.remote.identity-base-url:}") String identityBaseUrl,
			@Value("${aicc.composition.remote.artwork-base-url:}") String artworkBaseUrl,
			@Value("${aicc.composition.remote.evaluation-base-url:}") String evaluationBaseUrl,
			@Value("${aicc.composition.remote.studio-base-url:}") String studioBaseUrl,
			@Value("${aicc.composition.remote.mentoring-base-url:}") String mentoringBaseUrl,
			@Value("${aicc.composition.remote.internal-key:}") String key,
			@Value("${aicc.composition.remote.connect-timeout:1s}") Duration connectTimeout,
			@Value("${aicc.composition.remote.read-timeout:3s}") Duration readTimeout
	) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for server-side composition");
		}
		this.identity = client("IDENTITY_SERVICE_BASE_URL", identityBaseUrl, key, connectTimeout, readTimeout);
		this.artwork = client("ARTWORK_SERVICE_BASE_URL", artworkBaseUrl, key, connectTimeout, readTimeout);
		this.evaluation = client("EVALUATION_SERVICE_BASE_URL", evaluationBaseUrl, key, connectTimeout, readTimeout);
		this.studio = client("STUDIO_SERVICE_BASE_URL", studioBaseUrl, key, connectTimeout, readTimeout);
		this.mentoring = client("MENTORING_SERVICE_BASE_URL", mentoringBaseUrl, key, connectTimeout, readTimeout);
	}

	public RestClient identity() {
		return identity;
	}

	public RestClient artwork() {
		return artwork;
	}

	public RestClient evaluation() {
		return evaluation;
	}

	public RestClient studio() {
		return studio;
	}

	public RestClient mentoring() {
		return mentoring;
	}

	private static RestClient client(String name, String baseUrl, String key, Duration connectTimeout,
			Duration readTimeout) {
		URI uri = baseUrl == null || baseUrl.isBlank() ? null : URI.create(baseUrl);
		if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalStateException(name + " must be an HTTP(S) URL for server-side composition");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder()
				.baseUrl(uri.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
	}
}
