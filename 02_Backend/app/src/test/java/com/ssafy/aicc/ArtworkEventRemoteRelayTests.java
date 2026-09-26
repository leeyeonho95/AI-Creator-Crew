package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.sun.net.httpserver.HttpServer;
import com.ssafy.aicc.artwork.outbox.ArtworkEventRelayTestAccess;

/**
 * 받는 쪽이 떨어져 있을 때(artwork-service → evaluation-service) 작품 이벤트를 HTTP 로 보낸다(MSA 4단계). 키·envelope 를
 * 싣고, 400 이면 멈추고 503 이면 간격을 두고 다시 보낸다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.artwork.outbox.fixed-delay=1h",
		"aicc.artwork.outbox.internal-api-key=artwork-relay-key",
		"aicc.artwork.outbox.retry-base-delay=1s",
		"aicc.artwork.outbox.retry-max-delay=4s"
})
class ArtworkEventRemoteRelayTests {

	private static final AtomicInteger STATUS = new AtomicInteger(200);
	private static final java.util.concurrent.atomic.AtomicReference<String> BODY =
			new java.util.concurrent.atomic.AtomicReference<>("{\"data\":{}}");
	private static final List<String> RECEIVED = new CopyOnWriteArrayList<>();
	private static final List<String> KEYS = new CopyOnWriteArrayList<>();
	private static final HttpServer SERVER = start();

	private static HttpServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/internal/v1/artwork-events", exchange -> {
				try (InputStream in = exchange.getRequestBody()) {
					RECEIVED.add(new String(in.readAllBytes(), StandardCharsets.UTF_8));
				}
				KEYS.add(String.valueOf(exchange.getRequestHeaders().getFirst("X-Internal-Api-Key")));
				byte[] response = BODY.get().getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(STATUS.get(), response.length);
				exchange.getResponseBody().write(response);
				exchange.close();
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	@DynamicPropertySource
	static void consumer(DynamicPropertyRegistry registry) {
		registry.add("aicc.artwork.outbox.consumer-base-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
	}

	@AfterAll
	static void stop() {
		SERVER.stop(0);
	}

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ApplicationContext context;

	private long creatorId;
	private long artworkId;

	@BeforeEach
	void seed() {
		STATUS.set(200);
		BODY.set("{\"data\":{}}");
		RECEIVED.clear();
		KEYS.clear();
		jdbc.sql("UPDATE artwork_outbox SET status = 'DELIVERED', delivered_at = now(), next_attempt_at = NULL"
				+ " WHERE status = 'PENDING'").update();
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id").param("n", "rr" + suffix)
				.query(Long.class).single();
		artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, '원격', 'ACTIVE', 'UPLOADED', false, :key, 'image/png', 1048576, 1024, 1024,
				        :hash, now() + interval '15 minutes', now())
				RETURNING id
				""").param("creatorId", creatorId).param("key", "works/rr/" + suffix + ".png")
				.param("hash", (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""))
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(artworkId)).update();
		jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM evaluation.candidate_artworks WHERE artwork_id = :id").param("id", artworkId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	@Test
	void sendsTheEnvelopeWithTheKey() {
		ArtworkEventRelayTestAccess.deliverPending(context);

		assertThat(RECEIVED).hasSize(1);
		assertThat(KEYS).containsExactly("artwork-relay-key");
		assertThat(RECEIVED.get(0)).contains("\"eventId\":\"artwork:" + artworkId + ":1\"")
				.contains("\"eventType\":\"artwork.activated.v1\"").contains("\"schemaVersion\":1")
				.contains("\"aggregateId\":\"" + artworkId + "\"").contains("\"version\":1");
		assertThat(status()).isEqualTo("DELIVERED");
	}

	@Test
	void stopsOnPermanentRejectionAndRetriesOnOutage() {
		STATUS.set(503);
		ArtworkEventRelayTestAccess.deliverPending(context);
		assertThat(status()).isEqualTo("PENDING");
		assertThat(jdbc.sql("SELECT next_attempt_at > now() FROM artwork_outbox WHERE aggregate_id = :id")
				.param("id", Long.toString(artworkId)).query(Boolean.class).single()).isTrue();

		// 404 는 수신 경로가 없거나 배포 중이다 — 그만두지 않는다
		STATUS.set(404);
		BODY.set("{\"code\":\"RESOURCE_NOT_FOUND\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		jdbc.sql("UPDATE artwork_outbox SET next_attempt_at = now() - interval '1 second' WHERE aggregate_id = :id")
				.param("id", Long.toString(artworkId)).update();
		ArtworkEventRelayTestAccess.deliverPending(context);
		assertThat(status()).isEqualTo("PENDING");

		STATUS.set(400);
		BODY.set("{\"code\":\"VALIDATION_FAILED\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		jdbc.sql("UPDATE artwork_outbox SET next_attempt_at = now() - interval '1 second' WHERE aggregate_id = :id")
				.param("id", Long.toString(artworkId)).update();
		ArtworkEventRelayTestAccess.deliverPending(context);
		assertThat(status()).isEqualTo("FAILED");
	}

	/** 수신 경로 404 뒤 경로가 돌아오면 전달된다 */
	@Test
	void deliversOnceTheMissingRouteIsBack() {
		STATUS.set(404);
		BODY.set("{\"code\":\"RESOURCE_NOT_FOUND\",\"message\":\"x\",\"traceId\":\"t\",\"fields\":[],\"details\":null}");
		ArtworkEventRelayTestAccess.deliverPending(context);
		assertThat(status()).isEqualTo("PENDING");

		STATUS.set(200);
		BODY.set("{\"data\":{}}");
		jdbc.sql("UPDATE artwork_outbox SET next_attempt_at = now() - interval '1 second' WHERE aggregate_id = :id")
				.param("id", Long.toString(artworkId)).update();
		ArtworkEventRelayTestAccess.deliverPending(context);
		assertThat(status()).isEqualTo("DELIVERED");
	}

	private String status() {
		return jdbc.sql("SELECT status FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(artworkId))
				.query(String.class).single();
	}
}
