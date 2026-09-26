package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ChainRpcException;
import com.ssafy.aicc.blockchain.client.ChainRpcFailure;

/**
 * 멘토링 지급·반환의 운영 재처리(6단계 정책 9). REJECTED·VOIDED 로 끝난 요청은 <b>체인에서 에스크로가 아직 잠겨 있을 때만</b> 다시 열고,
 * 체인이 이미 지급·반환됐다고 하거나 읽지 못하면 아무것도 바꾸지 않는다. RPC 는 목으로 바꾼다 — 실제 체인에 닿지 않는다.
 */
@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"aicc.blockchain.enabled=true",
		"AICC_SERVICE_INTERNAL_KEY=verify-key-123",
		"CONTRACT_TOKEN_ADDRESS=0x0000000000000000000000000000000000000001",
		"CONTRACT_ESCROW_ADDRESS=" + BlockchainMentoringReprocessHttpTests.ESCROW,
		"CHAIN_LISTENER_BASE_URL=http://127.0.0.1:1",
		"INTERNAL_KEY=dummy",
		"CHAIN_RPC_URL=http://127.0.0.1:1",
		"CHAIN_RECEIPT_POLL_ENABLED=false",
		"WORK_REGISTRATION_ENABLED=false"
})
class BlockchainMentoringReprocessHttpTests {
	static final String ESCROW = "0x00000000000000000000000000000000000000bb";
	private static final String KEY = "verify-key-123";
	private static final String BODY = "{\"operator\":\"admin:7\"}";

	@Container
	static final PostgreSQLContainer postgres =
			new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("BLOCKCHAIN_DB_URL", postgres::getJdbcUrl);
		registry.add("BLOCKCHAIN_DB_USERNAME", postgres::getUsername);
		registry.add("BLOCKCHAIN_DB_PASSWORD", postgres::getPassword);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ChainRpcClient chainRpc;

	/** 체인이 아직 Requested(1) 면 같은 요청을 REQUESTED 로 다시 연다 — 다음 제출은 새 시도다 */
	@Test
	void reopensOnlyWhenTheEscrowIsStillLocked() throws Exception {
		failed("MENTORING_RELEASE", 7001, "VOIDED");
		when(chainRpc.mentoringEscrowStatus(ESCROW, BigInteger.valueOf(7001))).thenReturn(1);

		reprocess("releases", 7001)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.outcome").value("REOPENED"))
				.andExpect(jsonPath("$.data.requestStatus").value("VOIDED"))
				.andExpect(jsonPath("$.data.chainStatus").value("REQUESTED"));
		assertThat(statusOf(7001, "MENTORING_RELEASE")).isEqualTo("REQUESTED");

		// 이미 열린 요청은 다시 손대지 않는다
		reprocess("releases", 7001).andExpect(jsonPath("$.data.outcome").value("NOT_FAILED"));
	}

	/** 체인이 이미 지급(2)·반환(4)됐다고 하면 DB 와 체인이 어긋난 것이다 — 바꾸지 않고 조사 대상으로 돌려준다 */
	@Test
	void leavesAMismatchForInvestigation() throws Exception {
		failed("MENTORING_REFUND", 7002, "REJECTED");
		when(chainRpc.mentoringEscrowStatus(ESCROW, BigInteger.valueOf(7002))).thenReturn(4);

		reprocess("refunds", 7002)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.outcome").value("INVESTIGATE"))
				.andExpect(jsonPath("$.data.chainStatus").value("REFUNDED"));
		assertThat(statusOf(7002, "MENTORING_REFUND")).isEqualTo("REJECTED");
	}

	@Test
	void changesNothingWhenTheChainIsUnreachable() throws Exception {
		failed("MENTORING_RELEASE", 7003, "REJECTED");
		when(chainRpc.mentoringEscrowStatus(eq(ESCROW), any()))
				.thenThrow(new ChainRpcException(ChainRpcFailure.UNAVAILABLE, null, null));

		reprocess("releases", 7003).andExpect(status().isServiceUnavailable());
		assertThat(statusOf(7003, "MENTORING_RELEASE")).isEqualTo("REJECTED");
	}

	@Test
	void refusesUnknownRequestsBadInputAndMissingKeys() throws Exception {
		reprocess("releases", 7999).andExpect(jsonPath("$.data.outcome").value("NOT_FOUND"));
		reprocess("payouts", 7001).andExpect(status().isBadRequest());
		mockMvc.perform(post("/internal/v1/mentorings/releases/7001/reprocess").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/internal/v1/mentorings/releases/7001/reprocess")
						.contentType(MediaType.APPLICATION_JSON).content(BODY))
				.andExpect(status().isUnauthorized());
		verify(chainRpc, never()).mentoringEscrowStatus(anyString(), eq(BigInteger.valueOf(7999)));
	}

	private org.springframework.test.web.servlet.ResultActions reprocess(String kind, long escrowRequestId)
			throws Exception {
		return mockMvc.perform(post("/internal/v1/mentorings/{kind}/{id}/reprocess", kind, escrowRequestId)
				.header("X-Internal-Api-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(BODY));
	}

	private void failed(String type, long escrowRequestId, String status) {
		String prefix = "MENTORING_RELEASE".equals(type) ? "mentoring:release:" : "mentoring:refund:";
		jdbc.sql("""
						INSERT INTO blockchain_requests (request_id, request_type, reference_type, reference_id,
						                                 canonical_payload, payload_hash, status, completed_at)
						VALUES (:requestId, :type, 'MENTORING_ESCROW', :ref, :payload, :hash, :status, CURRENT_TIMESTAMP)
						""")
				.param("requestId", prefix + escrowRequestId)
				.param("type", type)
				.param("ref", Long.toString(escrowRequestId))
				.param("payload", type + "|v1|" + escrowRequestId + "|1")
				.param("hash", "0".repeat(64))
				.param("status", status)
				.update();
	}

	private String statusOf(long escrowRequestId, String type) {
		return jdbc.sql("SELECT status FROM blockchain_requests WHERE reference_id = :ref AND request_type = :type")
				.param("ref", Long.toString(escrowRequestId)).param("type", type)
				.query(String.class).single();
	}
}
