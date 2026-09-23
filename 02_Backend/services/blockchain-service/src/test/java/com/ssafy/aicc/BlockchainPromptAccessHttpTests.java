package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
 * {@code GET /internal/v1/prompt-unlocks/{artworkId}/access} — 프롬프트 열람권 확인.
 *
 * <p>app 은 이 답이 {@code true} 일 때만 {@code prompt_unlocks} 에 적고 본문을 보여 준다. 그래서
 * <b>형식이 틀린 요청은 체인을 부르기 전에 400</b>, <b>체인에 못 닿으면 503</b>(app 이 「잠시 후 다시」로
 * 바꾼다)이어야 한다. RPC 는 목으로 바꾼다 — 실제 체인에 닿지 않는다.
 */
@Testcontainers
@AutoConfigureMockMvc
@SpringBootTest(properties = {
		"aicc.blockchain.enabled=true",
		"AICC_SERVICE_INTERNAL_KEY=verify-key-123",
		"CONTRACT_TOKEN_ADDRESS=0x0000000000000000000000000000000000000001",
		"CONTRACT_UNLOCK_ADDRESS=" + BlockchainPromptAccessHttpTests.UNLOCK,
		"CHAIN_LISTENER_BASE_URL=http://127.0.0.1:1",
		"INTERNAL_KEY=dummy",
		"CHAIN_RPC_URL=http://127.0.0.1:1",
		"CHAIN_RECEIPT_POLL_ENABLED=false",
		"WORK_REGISTRATION_ENABLED=false"
})
class BlockchainPromptAccessHttpTests {
	static final String UNLOCK = "0x00000000000000000000000000000000000000aa";
	private static final String KEY = "verify-key-123";
	private static final String BUYER = "0x6666666666666666666666666666666666666666";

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

	@MockitoBean
	private ChainRpcClient chainRpc;

	@Test
	void answersWhatTheContractSays() throws Exception {
		when(chainRpc.promptHasAccess(UNLOCK, 7L, BUYER)).thenReturn(true);

		mockMvc.perform(get("/internal/v1/prompt-unlocks/7/access").param("buyerAddress", BUYER)
						.header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.hasAccess").value(true));
	}

	@Test
	void rejectsAMalformedBuyerBeforeTouchingTheChain() throws Exception {
		mockMvc.perform(get("/internal/v1/prompt-unlocks/7/access").param("buyerAddress", "not-a-wallet")
						.header("X-Internal-Api-Key", KEY))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get("/internal/v1/prompt-unlocks/0/access").param("buyerAddress", BUYER)
						.header("X-Internal-Api-Key", KEY))
				.andExpect(status().isBadRequest());

		verify(chainRpc, never()).promptHasAccess(anyString(), anyLong(), anyString());
	}

	@Test
	void answers503WhenTheChainIsUnreachable() throws Exception {
		when(chainRpc.promptHasAccess(eq(UNLOCK), anyLong(), anyString()))
				.thenThrow(new ChainRpcException(ChainRpcFailure.UNAVAILABLE, null, null));

		mockMvc.perform(get("/internal/v1/prompt-unlocks/7/access").param("buyerAddress", BUYER)
						.header("X-Internal-Api-Key", KEY))
				.andExpect(status().isServiceUnavailable());
	}

	@Test
	void requiresTheInternalKey() throws Exception {
		mockMvc.perform(get("/internal/v1/prompt-unlocks/7/access").param("buyerAddress", BUYER))
				.andExpect(status().isUnauthorized());
		verify(chainRpc, never()).promptHasAccess(anyString(), anyLong(), anyString());
	}
}
