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
 *
 * <p><b>요청 스레드는 Artwork 를 기다리지 않는다</b>(4단계 마일스톤 🔴). 부르는 쪽(랭킹·월간·시즌)이 읽기 트랜잭션 안에서
 * 묻기 때문에, 여기서 HTTP 를 기다리면 Artwork 가 응답 없이 멈춘 동안 DB 커넥션이 모두 묶여 이미 받은 pair 의 pick 까지
 * 막혔다. 그래서 새로 받기는 전용 스레드 하나가 주기마다(그리고 만료된 목록을 요청이 만났을 때) 하고(동시에 하나만),
 * 요청은 들고 있는 목록을 곧바로 쓴다. 실패하면
 * {@link #RETRY_AFTER_FAILURE} 동안 다시 부르지 않는다. 기동할 때 한 번 받아 두고(최대 read-timeout), 그때 못 받았으면
 * 받을 때까지 503 이다(Artwork 가 멈춘 채 재시작한 경우).
 */
@Component
@ConditionalOnProperty(prefix = "aicc.evaluation.artwork-remote", name = "enabled", havingValue = "true")
public class RemoteStyleCatalog implements StyleCatalog {

	private static final Logger log = LoggerFactory.getLogger(RemoteStyleCatalog.class);
	private static final ParameterizedTypeReference<ApiResponse<StyleList>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	/** 새로 받기가 실패한 뒤 다시 부르기까지 기다리는 시간 */
	static final Duration RETRY_AFTER_FAILURE = Duration.ofSeconds(10);

	private final RestClient client;
	private final Duration refresh;
	private final Clock clock;
	private final java.util.concurrent.ScheduledExecutorService refresher = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
			runnable -> {
				Thread thread = new Thread(runnable, "style-catalog-refresh");
				thread.setDaemon(true);
				return thread;
			});
	private final java.util.concurrent.atomic.AtomicBoolean refreshing = new java.util.concurrent.atomic.AtomicBoolean();
	private volatile Snapshot snapshot;
	private volatile Instant nextAttemptAt = Instant.MIN;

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

	/** 기동할 때 한 번 받아 둔다. 요청이 오기 전에 목록이 있게 */
	@org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
	void warmUp() {
		// 요청이 없어도 주기마다 새로 받는다. Artwork 가 늦게 떠서 기동 때 못 받았어도 첫 요청 전에 채워진다(5·6단계 마일스톤 🟡)
		refresher.scheduleWithFixedDelay(this::refreshSoon, refresh.toMillis(), refresh.toMillis(),
				java.util.concurrent.TimeUnit.MILLISECONDS);
		java.util.concurrent.Future<?> first = refreshSoon();
		if (first == null) {
			return;
		}
		try {
			first.get(30, java.util.concurrent.TimeUnit.SECONDS);
		} catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException exception) {
			log.warn("기동 때 화풍 목록을 받지 못했다. 받을 때까지 투표 시작·랭킹은 503 이다");
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
	}

	@jakarta.annotation.PreDestroy
	void close() {
		refresher.shutdownNow();
	}

	private List<Style> current() {
		Snapshot held = snapshot;
		if (held == null || !held.fetchedAt().plus(refresh).isAfter(clock.instant())) {
			refreshSoon();
		}
		if (held == null) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
		return held.styles();
	}

	/** @return 이번에 새로 받기를 시작했으면 그 작업, 이미 받는 중이거나 실패 직후면 null */
	private java.util.concurrent.Future<?> refreshSoon() {
		if (clock.instant().isBefore(nextAttemptAt) || !refreshing.compareAndSet(false, true)) {
			return null;
		}
		try {
			return refresher.submit(this::fetch);
		} catch (java.util.concurrent.RejectedExecutionException closing) {
			refreshing.set(false);
			return null;
		}
	}

	private void fetch() {
		Snapshot held = snapshot;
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
			snapshot = new Snapshot(styles, clock.instant());
			nextAttemptAt = Instant.MIN;
		} catch (RuntimeException unavailable) {
			nextAttemptAt = clock.instant().plus(RETRY_AFTER_FAILURE);
			if (held != null) {
				log.warn("화풍 목록을 새로 받지 못해 {} 에 받은 목록을 쓴다 reason={}: {}", held.fetchedAt(),
						unavailable.getClass().getSimpleName(), unavailable.getMessage());
			} else {
				log.warn("화풍 목록을 받지 못했다 reason={}: {}", unavailable.getClass().getSimpleName(),
						unavailable.getMessage());
			}
			throw unavailable;
		} finally {
			refreshing.set(false);
		}
	}

	private record Snapshot(List<Style> styles, Instant fetchedAt) {
	}

	private record StyleList(List<Item> items) {
	}

	private record Item(long id, String code, String displayName) {
	}
}
