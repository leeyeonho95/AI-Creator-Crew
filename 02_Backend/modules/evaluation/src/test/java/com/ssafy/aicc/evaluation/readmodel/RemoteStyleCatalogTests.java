package com.ssafy.aicc.evaluation.readmodel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ssafy.aicc.common.error.BusinessException;
import com.sun.net.httpserver.HttpServer;

/**
 * 원격 화풍 목록은 요청 스레드에서 Artwork 를 기다리지 않는다(4단계 마일스톤 🔴 회귀). Artwork 가 응답 없이 멈춰도 곧바로
 * 답하고(들고 있는 목록 또는 503), 새로 받기는 한 번에 하나만, 실패 뒤에는 잠시 다시 부르지 않는다.
 */
class RemoteStyleCatalogTests {

	private static final String KEY = "style-key";

	private enum Mode { OK, FAIL, HANG }

	private final AtomicReference<Mode> mode = new AtomicReference<>(Mode.OK);
	private final AtomicInteger requests = new AtomicInteger();
	private final MutableClock clock = new MutableClock();
	private HttpServer artwork;
	private RemoteStyleCatalog catalog;

	@BeforeEach
	void start() throws IOException {
		artwork = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		artwork.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
		artwork.createContext("/internal/v1/artworks/styles", exchange -> {
			requests.incrementAndGet();
			Mode now = mode.get();
			if (now == Mode.HANG) {
				try {
					Thread.sleep(5_000);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				}
			}
			byte[] body = (now == Mode.OK
					? "{\"data\":{\"items\":[{\"id\":7,\"code\":\"style-7\",\"displayName\":\"화풍\"}]}}"
					: "{\"code\":\"EXTERNAL_SERVICE_UNAVAILABLE\"}").getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(now == Mode.OK ? 200 : 503, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		artwork.start();
		catalog = new RemoteStyleCatalog(URI.create("http://127.0.0.1:" + artwork.getAddress().getPort()), KEY,
				Duration.ofSeconds(1), Duration.ofSeconds(3), Duration.ofMinutes(1), clock);
	}

	@AfterEach
	void stop() {
		catalog.close();
		artwork.stop(0);
	}

	@Test
	void answersAtOnceWhileArtworkHangsBeforeTheFirstList() throws Exception {
		mode.set(Mode.HANG);

		long started = System.nanoTime();
		for (int i = 0; i < 20; i++) {
			assertThatThrownBy(() -> catalog.isActiveStyle(7)).isInstanceOf(BusinessException.class);
		}
		assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(500));
		// 20번 물어도 새로 받기는 하나만 나간다
		awaitRequests(1);
		Thread.sleep(200);
		assertThat(requests.get()).isEqualTo(1);
	}

	@Test
	void keepsServingTheLastListWhileArtworkHangs() throws Exception {
		catalog.warmUp();
		assertThat(catalog.isActiveStyle(7)).isTrue();
		mode.set(Mode.HANG);
		clock.advance(Duration.ofMinutes(2));

		long started = System.nanoTime();
		for (int i = 0; i < 50; i++) {
			assertThat(catalog.isActiveStyle(7)).isTrue();
		}
		assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(500));
		awaitRequests(2);
		Thread.sleep(200);
		assertThat(requests.get()).isEqualTo(2);
	}

	@Test
	void waitsBeforeCallingAgainAfterAFailure() throws Exception {
		catalog.warmUp();
		mode.set(Mode.FAIL);
		clock.advance(Duration.ofMinutes(2));

		assertThat(catalog.isActiveStyle(7)).isTrue();
		awaitRequests(2);
		Thread.sleep(200);
		for (int i = 0; i < 10; i++) {
			assertThat(catalog.isActiveStyle(7)).isTrue();
		}
		assertThat(requests.get()).isEqualTo(2);

		// 기다림이 끝나면 다시 부르고, 돌아온 Artwork 의 목록을 받는다
		mode.set(Mode.OK);
		clock.advance(RemoteStyleCatalog.RETRY_AFTER_FAILURE.plusSeconds(1));
		catalog.isActiveStyle(7);
		awaitRequests(3);
	}

	private void awaitRequests(int expected) throws InterruptedException {
		for (int i = 0; i < 100 && requests.get() < expected; i++) {
			Thread.sleep(20);
		}
		assertThat(requests.get()).isEqualTo(expected);
	}

	private static final class MutableClock extends Clock {

		private volatile Instant now = Instant.parse("2026-09-24T00:00:00Z");

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}
}
