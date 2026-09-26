package com.ssafy.aicc.evaluation.reward;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.sun.net.httpserver.HttpServer;

/**
 * 보상 요청의 영구 거절은 상태 코드만이 아니라 Blockchain Service 오류 코드까지 맞아야 한다(결정 #33). 같은 청구 ID 에 다른 값
 * ({@code IDEMPOTENCY_CONFLICT})·입력 오류({@code VALIDATION_FAILED})만 영구 거절이고, 경로 없음·Gateway 의 400·409 는
 * 일시 장애로 본다 — 같은 청구로 다시 보내면 풀릴 수 있다.
 */
class RewardRequestClientTests {

	private final AtomicInteger status = new AtomicInteger();
	private final AtomicReference<String> body = new AtomicReference<>();
	private HttpServer server;
	private RewardRequestClient client;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal/v1/rewards/", exchange -> {
			byte[] response = body.get().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status.get(), response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		client = new RewardRequestClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "key",
				Duration.ofSeconds(1), Duration.ofSeconds(2));
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void treatsOnlyTheIdempotencyConflictCodeAsAConflict() {
		respond(409, "{\"code\":\"IDEMPOTENCY_CONFLICT\",\"message\":\"x\"}");
		assertThatThrownBy(() -> client.game(1L, 2L, "0x" + "1".repeat(40), 3))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", CommonErrorCode.CONFLICT);

		respond(409, "<html>conflict</html>");
		assertThatThrownBy(() -> client.game(1L, 2L, "0x" + "1".repeat(40), 3))
				.hasFieldOrPropertyWithValue("errorCode", CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	@Test
	void treatsOnlyTheValidationCodeAsAnInputError() {
		respond(400, "{\"code\":\"VALIDATION_FAILED\"}");
		assertThatThrownBy(() -> client.session(1L, 2L, "0x" + "1".repeat(40), 3))
				.hasFieldOrPropertyWithValue("errorCode", CommonErrorCode.VALIDATION_FAILED);

		respond(400, "Bad Request");
		assertThatThrownBy(() -> client.session(1L, 2L, "0x" + "1".repeat(40), 3))
				.hasFieldOrPropertyWithValue("errorCode", CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}

	private void respond(int code, String json) {
		status.set(code);
		body.set(json);
	}
}
