package com.ssafy.aicc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"aicc.blockchain.enabled=true",
		"AICC_SERVICE_INTERNAL_KEY=verify-key-123",
		"CONTRACT_TOKEN_ADDRESS=0x0000000000000000000000000000000000000001",
		"CHAIN_LISTENER_BASE_URL=http://127.0.0.1:1",
		"INTERNAL_KEY=dummy",
		"CHAIN_RPC_URL=http://127.0.0.1:1",
		"CHAIN_RECEIPT_POLL_ENABLED=false",
		"WORK_REGISTRATION_ENABLED=false"
})
class BlockchainInternalApiKeyHttpTests {
	private static final String SESSION_BODY = """
			{"claimId":219,"userId":1,"walletAddress":"0x6666666666666666666666666666666666666666","completedPairs":10}
			""".trim();
	private static final String KEY = "verify-key-123";

	@Container
	static final PostgreSQLContainer postgres =
			new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("BLOCKCHAIN_DB_URL", postgres::getJdbcUrl);
		registry.add("BLOCKCHAIN_DB_USERNAME", postgres::getUsername);
		registry.add("BLOCKCHAIN_DB_PASSWORD", postgres::getPassword);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void rejectsPathVariantsBeforeCreatingAnyRewardRequest() throws IOException {
		Long before = jdbc.queryForObject("SELECT count(*) FROM blockchain_requests", Long.class);
		RequestCase[] endpoints = {
				new RequestCase("POST", "/rewards/signup"),
				new RequestCase("POST", "/rewards/sessions"),
				new RequestCase("POST", "/work-registrations"),
				new RequestCase("POST", "/rewards/games"),
				new RequestCase("GET", "/requests/missing"),
				new RequestCase("POST", "/requests/confirmed-tx-hashes:batch-get"),
				new RequestCase("POST", "/mentorings/releases"),
				new RequestCase("POST", "/mentorings/refunds"),
				new RequestCase("GET", "/work-registrations/1"),
				new RequestCase("GET", "/wallets/0x6666666666666666666666666666666666666666/token-balance"),
				new RequestCase("GET", "/receipts/0x0000000000000000000000000000000000000000000000000000000000000001/studio-burn"),
				new RequestCase("GET", "/receipts/0x0000000000000000000000000000000000000000000000000000000000000001/mentoring-escrow"),
				new RequestCase("GET", "/receipts/0x0000000000000000000000000000000000000000000000000000000000000001/mentoring-decline"),
				new RequestCase("GET", "/prompt-unlocks/7/access?buyerAddress=0x6666666666666666666666666666666666666666")
		};
		for (RequestCase endpoint : endpoints) {
			for (String prefix : new String[] {"/internal", "/internal;a=b", "/%69nternal", "//internal"}) {
				String path = prefix + "/v1" + endpoint.suffix();
				assertEquals(401, send(endpoint.method(), path,
						"POST".equals(endpoint.method()) ? "{}" : null, null).status(), path);
			}
		}
		assertEquals(401, send("POST", "/internal;a=b/v1/rewards/sessions", SESSION_BODY, "wrong-key").status());
		assertEquals(401, send("POST", "/internal;a=b/v1/rewards/sessions", SESSION_BODY, "").status());
		assertEquals(401, send("POST", "/%69nternal/v1/rewards/sessions", SESSION_BODY, "wrong-key").status());
		assertEquals(401, send("POST", "/internal/v1/rewards/sessions", SESSION_BODY, "").status());
		assertEquals(before, jdbc.queryForObject("SELECT count(*) FROM blockchain_requests", Long.class));
	}

	@Test
	void acceptsCorrectKeyAndKeepsHealthEndpointsPublic() throws IOException {
		Long before = jdbc.queryForObject("SELECT count(*) FROM blockchain_requests", Long.class);
		assertEquals(200, send("GET", "/actuator/health", null, null).status());
		assertEquals(200, send("GET", "/actuator/health/liveness", null, null).status());
		assertEquals(200, send("GET", "/actuator/health/readiness", null, null).status());
		assertEquals(200, send("GET", "/actuator/info", null, null).status());
		assertEquals(401, send("GET", "/actuator/env", null, null).status());

		Response first = send("POST", "/internal/v1/rewards/sessions", SESSION_BODY, KEY);
		assertEquals(202, first.status());
		assertTrue(first.raw().contains("\"created\":true"));
		Response repeated = send("POST", "/internal/v1/rewards/sessions", SESSION_BODY, KEY);
		assertEquals(200, repeated.status());
		assertTrue(repeated.raw().contains("\"created\":false"));
		assertEquals(200, send("POST", "/internal;a=b/v1/rewards/sessions", SESSION_BODY, KEY).status());
		assertEquals(200, send("POST", "/%69nternal/v1/rewards/sessions", SESSION_BODY, KEY).status());
		assertEquals(before + 1L, jdbc.queryForObject("SELECT count(*) FROM blockchain_requests", Long.class));
	}

	private Response send(String method, String rawPath, String body, String key) throws IOException {
		byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
		StringBuilder request = new StringBuilder()
				.append(method).append(' ').append(rawPath).append(" HTTP/1.1\r\n")
				.append("Host: 127.0.0.1\r\n")
				.append("Connection: close\r\n");
		if (key != null) request.append("X-Internal-Api-Key: ").append(key).append("\r\n");
		if (body != null) request.append("Content-Type: application/json\r\n")
				.append("Content-Length: ").append(payload.length).append("\r\n");
		request.append("\r\n");
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
			socket.setSoTimeout(10_000);
			socket.getOutputStream().write(request.toString().getBytes(StandardCharsets.US_ASCII));
			socket.getOutputStream().write(payload);
			socket.getOutputStream().flush();
			String raw = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			String[] firstLine = raw.split("\\r?\\n", 2);
			return new Response(Integer.parseInt(firstLine[0].split(" ")[1]), raw);
		}
	}

	private record Response(int status, String raw) {
	}

	private record RequestCase(String method, String suffix) {
	}
}
