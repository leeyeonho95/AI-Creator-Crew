package com.ssafy.aicc.artwork.chain;

import static org.assertj.core.api.Assertions.assertThat;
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

import com.ssafy.aicc.artwork.registration.WorkRegistrationRequest;
import com.ssafy.aicc.common.error.BusinessException;
import com.sun.net.httpserver.HttpServer;

/** 작품 등록 요청(Artwork → Blockchain Service). 같은 작품을 다시 보내도 요청은 하나이고, 409·400·그 밖을 나눠 답한다 */
class ArtworkBlockchainClientRegisterWorkTest {

	private HttpServer server;
	private final AtomicInteger status = new AtomicInteger(201);
	private final AtomicReference<String> body = new AtomicReference<>();
	private ArtworkBlockchainClient client;

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal/v1/work-registrations", exchange -> {
			exchange.getRequestBody().readAllBytes();
			byte[] response = body.get().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status.get(), response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();
		client = new ArtworkBlockchainClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "key",
				Duration.ofSeconds(1), Duration.ofSeconds(2));
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	@Test
	void returnsTheRequestAndWhetherItWasCreated() {
		body.set("{\"data\":{\"requestId\":\"work-registration:7\",\"status\":\"PENDING\",\"created\":true}}");
		assertThat(client.registerWork(request())).isEqualTo(
				new ArtworkBlockchainClient.RegistrationRequest("work-registration:7", "PENDING", true));

		status.set(200);
		body.set("{\"data\":{\"requestId\":\"work-registration:7\",\"status\":\"PENDING\",\"created\":false}}");
		assertThat(client.registerWork(request()).created()).isFalse();
	}

	@Test
	void classifiesRejections() {
		status.set(409);
		body.set("{\"code\":\"IDEMPOTENCY_CONFLICT\"}");
		assertThatThrownBy(() -> client.registerWork(request())).isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode().code()).isEqualTo("CONFLICT");
		status.set(400);
		body.set("{\"code\":\"VALIDATION_FAILED\"}");
		assertThatThrownBy(() -> client.registerWork(request()))
				.extracting(e -> ((BusinessException) e).errorCode().code()).isEqualTo("VALIDATION_FAILED");
		status.set(503);
		body.set("{}");
		assertThatThrownBy(() -> client.registerWork(request()))
				.extracting(e -> ((BusinessException) e).errorCode().code()).isEqualTo("EXTERNAL_SERVICE_UNAVAILABLE");
	}

	private static WorkRegistrationRequest request() {
		return new WorkRegistrationRequest(7L, 1, "0x" + "a".repeat(64), "0x" + "b".repeat(64), "UPLOADED",
				"0x" + "c".repeat(40), "ipfs://meta");
	}
}
