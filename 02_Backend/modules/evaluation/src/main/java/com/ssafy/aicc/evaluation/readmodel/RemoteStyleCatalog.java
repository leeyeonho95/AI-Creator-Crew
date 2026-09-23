package com.ssafy.aicc.evaluation.readmodel;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.evaluation.application.StyleCatalog;

/**
 * evaluation-service 의 {@link StyleCatalog} — 활성 화풍 목록을 Artwork 내부 API
 * ({@code GET /internal/v1/artworks/styles})에서 받아 잠시 들고 있는다(MSA 4단계). 같은 app 안에서는
 * {@code ArtworkStyleCatalog} 가 Artwork 를 바로 부른다.
 *
 * <p>화풍은 관리자가 가끔 켜고 끄는 값이라 {@code refresh}(기본 1분)마다 다시 받는다. <b>Artwork 가 멈추면 마지막으로
 * 받은 목록을 계속 쓴다</b> — 투표 시작·랭킹이 Artwork 장애에 묶이지 않게. 한 번도 받지 못했으면 503 이다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.evaluation.artwork-remote", name = "enabled", havingValue = "true")
public class RemoteStyleCatalog implements StyleCatalog {

	private static final Logger log = LoggerFactory.getLogger(RemoteStyleCatalog.class);
	private static final ParameterizedTypeReference<ApiResponse<StyleList>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;
	private final Duration refresh;
	private final Clock clock;
	private volatile Snapshot snapshot;

	RemoteStyleCatalog(
			@Value("${aicc.evaluation.artwork-remote.base-url}") URI baseUrl,
			@Value("${aicc.evaluation.internal-api.key:${AICC_SERVICE_INTERNAL_KEY:}}") String key,
			@Value("${aicc.evaluation.artwork-remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.evaluation.artwork-remote.read-timeout:3s}") Duration readTimeout,
			@Value("${aicc.evaluation.artwork-remote.style-refresh:1m}") Duration refresh,
			Clock clock
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException("ARTWORK_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the remote style catalog");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		this.client = RestClient.builder().baseUrl(baseUrl.toString())
				.defaultHeader("X-Internal-Api-Key", key)
				.requestFactory(factory).build();
		this.refresh = refresh;
		this.clock = clock;
	}

	@Override
	public List<Style> activeStyles() {
		return current();
	}

	@Override
	public boolean isActiveStyle(long styleTagId) {
		return current().stream().anyMatch(style -> style.tagId() == styleTagId);
	}

	private List<Style> current() {
		Snapshot held = snapshot;
		Instant now = clock.instant();
		if (held != null && held.fetchedAt().plus(refresh).isAfter(now)) {
			return held.styles();
		}
		try {
			ApiResponse<StyleList> response = client.get().uri("/internal/v1/artworks/styles")
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(RESPONSE_TYPE);
			if (response == null || response.data() == null || response.data().items() == null) {
				throw new IllegalStateException("artwork styles response has no items");
			}
			List<Style> styles = response.data().items().stream()
					.map(item -> new Style(item.id(), item.code(), item.displayName()))
					.toList();
			snapshot = new Snapshot(styles, now);
			return styles;
		} catch (RuntimeException unavailable) {
			if (held != null) {
				log.warn("화풍 목록을 새로 받지 못해 {} 에 받은 목록을 쓴다 reason={}", held.fetchedAt(),
						unavailable.getClass().getSimpleName());
				return held.styles();
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	private record Snapshot(List<Style> styles, Instant fetchedAt) {
	}

	private record StyleList(List<Item> items) {
	}

	private record Item(long id, String code, String displayName) {
	}
}
