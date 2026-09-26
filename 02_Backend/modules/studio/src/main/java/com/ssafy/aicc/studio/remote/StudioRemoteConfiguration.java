package com.ssafy.aicc.studio.remote;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.ssafy.aicc.studio.application.BaseImageKeyPort;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort;
import com.ssafy.aicc.studio.application.GeneratedArtworkStatePort;
import com.ssafy.aicc.studio.application.StudioWalletLookup;

/**
 * studio-service 의 원격 포트(MSA 5단계). 작품 등록·작품 상태·기준 그림은 Artwork 내부 API, 지갑은 Identity 내부 API 로 묻는다.
 * 같은 app 안에서는 app 의 어댑터가 두 모듈을 바로 부르고 이 설정은 꺼져 있다({@code aicc.studio.remote.enabled}).
 *
 * <p>키가 비었거나 주소가 HTTP(S) 가 아니면 기동하지 않는다 — 조용히 떠서 모든 생성이 실패하는 것보다 낫다.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "aicc.studio.remote", name = "enabled", havingValue = "true")
class StudioRemoteConfiguration {

	private final String key;
	private final Duration connectTimeout;
	private final Duration readTimeout;

	StudioRemoteConfiguration(
			@Value("${aicc.studio.remote.internal-key:}") String key,
			@Value("${aicc.studio.remote.connect-timeout:2s}") Duration connectTimeout,
			// 작품 등록은 Artwork 가 객체(1~2MB)를 내려받아 해시한 뒤 답한다
			@Value("${aicc.studio.remote.read-timeout:10s}") Duration readTimeout
	) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for studio remote calls");
		}
		if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
				|| readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
			throw new IllegalStateException("STUDIO_REMOTE_*_TIMEOUT must be greater than zero");
		}
		this.key = key;
		this.connectTimeout = connectTimeout;
		this.readTimeout = readTimeout;
	}

	@Bean
	GeneratedArtworkPort remoteGeneratedArtworkPort(
			@Value("${aicc.studio.remote.artwork-base-url}") URI artworkBaseUrl) {
		return new RemoteGeneratedArtworkAdapter(client(artworkBaseUrl, "ARTWORK_SERVICE_BASE_URL"));
	}

	@Bean
	GeneratedArtworkStatePort remoteGeneratedArtworkStates(
			@Value("${aicc.studio.remote.artwork-base-url}") URI artworkBaseUrl) {
		return new RemoteGeneratedArtworkStates(client(artworkBaseUrl, "ARTWORK_SERVICE_BASE_URL"));
	}

	/** 「기준 그림에서 고치기」가 쓸 저장 키. app 에서는 {@code JdbcBaseImageKeyAdapter} 가 같은 일을 한다 */
	@Bean
	BaseImageKeyPort remoteBaseImageKeys(
			@Value("${aicc.studio.remote.artwork-base-url}") URI artworkBaseUrl) {
		return new RemoteBaseImageKeys(client(artworkBaseUrl, "ARTWORK_SERVICE_BASE_URL"));
	}

	@Bean
	StudioWalletLookup remoteStudioWalletLookup(
			@Value("${aicc.studio.remote.identity-base-url}") URI identityBaseUrl) {
		return new RemoteStudioWalletLookup(client(identityBaseUrl, "IDENTITY_SERVICE_BASE_URL"));
	}

	private RestClient client(URI baseUrl, String name) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException(name + " must be an HTTP(S) URL");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder()
				.baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory)
				.build();
	}
}
