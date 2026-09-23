package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * `POST /api/studio/jobs/{id}/settle` — 소각 정산.
 *
 * <p><b>여기가 공짜 생성이 열릴 수 있는 자리다.</b> 소각은 사용자 지갑이 보낸 트랜잭션이라
 * 우리 릴레이어 기록에 없다. 해시만 받고 홀드를 풀어주면 아무 해시나 보내 무한히 만들 수
 * 있다.
 *
 * <p>영수증 내용 판정(남의 영수증·금액·사유·컨트랙트·되돌림)은 Blockchain Service 가 한다 —
 * {@code SpentEventDecoderTest}. 여기서는 app 이 그 답을 어떻게 쓰는지 본다: 거절이면 장부를
 * 닫지 않고, <b>같은 영수증 재사용</b>은 app 장부가 막는다.
 *
 * <p>영수증이 아직 없으면 <b>오류가 아니라 PENDING</b> 이다. 사용자는 이미 서명을 마쳤고
 * 그림도 받았으므로, 거기서 실패를 띄우면 다 끝난 일을 실패로 보여주게 된다.
 */
@Import(TestcontainersConfiguration.class)
/* 원격 모드를 켜야 영수증 확인 경로가 산다. 끄면 서비스가 「지금은 확인할 수 없습니다」(503)로
   빠져 정작 보려던 검증을 하나도 못 본다. 클라이언트는 아래에서 목으로 바꾸므로 주소는 안 쓰인다.
   플래그를 고정하는 이유는 PlayFinishApiTests 와 같다: 셸에 .env 값이 남은 기계에서만
   결과가 달라지는 것을 막는다 */
@SpringBootTest(properties = {
		"aicc.blockchain.remote.enabled=true",
		"aicc.blockchain.remote.base-url=http://localhost:1",
		"aicc.blockchain.remote.internal-key=test",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.mentoring-release.enabled=false",
		"aicc.blockchain.mentoring-refund.enabled=false"
})
@AutoConfigureMockMvc
class StudioSettleApiTests {

	/* DB 는 소문자만 받는다(ck_users_wallet_address_format) */
	private static final String WALLET = "0xabc0000000000000000000000000000000000001";
	private static final String TX = "0x" + "11".repeat(32);

	private static final int HOLD = 3;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private BlockchainRemoteClient blockchain;

	private long userId;
	private String jobId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname, wallet_address) VALUES (:n, :w) RETURNING id")
				// 닉네임은 2~12자다(ck_users_nickname_length)
				.param("n", "st-" + UUID.randomUUID().toString().substring(0, 8))
				.param("w", WALLET)
				.query(Long.class).single();
		jobId = insertSucceededJob();
		/* 정산 응답에 「쓸 수 있는 금액」이 실린다. 목이 null 을 주면 거기서 터지므로
		   잔액도 같이 세워둔다 - 10 T 를 들고 있는 사람이다 */
		when(blockchain.tokenBalance(anyString())).thenReturn(new BlockchainRemoteClient.TokenBalanceSnapshot(
				WALLET, "10" + "0".repeat(18), 18, "CREW", "1"));
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void closesTheLedgerWhenTheReceiptMatches() throws Exception {
		givenConfirmedBurn();

		mockMvc.perform(settle(jobId, TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));

		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isEqualTo(TX);
		// 잡 주인의 지갑과 홀드 금액으로 확인해야 한다. 화면이 보낸 값이 아니다
		verify(blockchain).verifyStudioBurn(TX, WALLET, HOLD);
	}

	/** 영수증이 아직 없다. 실패가 아니라 기다리는 중이다 — 장부는 안 닫는다. */
	@Test
	void answersPendingWhileTheReceiptIsNotMinedYet() throws Exception {
		when(blockchain.verifyStudioBurn(anyString(), anyString(), anyInt())).thenReturn(false);

		mockMvc.perform(settle(jobId, TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("PENDING"));

		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isNull();
	}

	/** Blockchain Service 가 영수증을 거절하면 400 이고 장부는 안 닫는다. */
	@Test
	void keepsTheLedgerOpenWhenTheReceiptIsRejected() throws Exception {
		when(blockchain.verifyStudioBurn(anyString(), anyString(), anyInt()))
				.thenThrow(new BusinessException(CommonErrorCode.VALIDATION_FAILED, "결제 영수증을 확인하지 못했습니다."));

		mockMvc.perform(settle(jobId, TX)).andExpect(status().isBadRequest());

		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isNull();
	}

	/** Blockchain Service 에 닿지 않으면 503 이고 장부는 안 닫는다. 같은 해시로 다시 부르면 된다. */
	@Test
	void keepsTheLedgerOpenWhenTheVerifierIsUnavailable() throws Exception {
		when(blockchain.verifyStudioBurn(anyString(), anyString(), anyInt()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 결제를 확인할 수 없습니다."));

		mockMvc.perform(settle(jobId, TX)).andExpect(status().isServiceUnavailable());

		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isNull();
	}

	/**
	 * <b>같은 영수증으로 두 잡을 닫을 수 없다.</b> 소각은 한 번인데 홀드가 둘 풀리면
	 * 한 장을 공짜로 만든 것이 된다.
	 */
	@Test
	void refusesToReuseOneReceiptForTwoJobs() throws Exception {
		givenConfirmedBurn();
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isOk());

		String second = insertSucceededJob();
		mockMvc.perform(settle(second, TX))
				.andExpect(result -> org.assertj.core.api.Assertions
						.assertThat(result.getResponse().getStatus()).isNotEqualTo(200));
		org.assertj.core.api.Assertions.assertThat(settledTxHash(second)).isNull();
	}

	/** 같은 잡을 같은 해시로 두 번 불러도 같은 답이다. 화면이 재시도하는 자리다. */
	@Test
	void isIdempotentForTheSameJobAndHash() throws Exception {
		givenConfirmedBurn();
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isOk());
		mockMvc.perform(settle(jobId, TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));
	}

	/** 남의 잡은 <b>404</b> 다. 403 을 주면 그 jobId 가 있다는 사실이 새어 나간다. */
	@Test
	void hidesSomeoneElsesJob() throws Exception {
		long other = jdbc.sql("INSERT INTO users (nickname) VALUES ('st-other') RETURNING id")
				.query(Long.class).single();
		try {
			mockMvc.perform(post("/api/studio/jobs/" + jobId + "/settle")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"txHash\":\"" + TX + "\"}")
							.with(authentication(actor(other))).with(csrf()))
					.andExpect(status().isNotFound());
		} finally {
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", other).update();
		}
	}

	@Test
	void rejectsAMalformedHashBeforeTouchingTheChain() throws Exception {
		mockMvc.perform(post("/api/studio/jobs/" + jobId + "/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"txHash\":\"not-a-hash\"}")
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isBadRequest());
		verify(blockchain, never()).verifyStudioBurn(anyString(), anyString(), anyInt());
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(post("/api/studio/jobs/" + jobId + "/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"txHash\":\"" + TX + "\"}").with(csrf()))
				.andExpect(status().isUnauthorized());
	}

	// ── 거들기 ──────────────────────────────────────────────

	private void givenConfirmedBurn() {
		when(blockchain.verifyStudioBurn(anyString(), anyString(), anyInt())).thenReturn(true);
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder settle(
			String job, String txHash) {
		return post("/api/studio/jobs/" + job + "/settle")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"txHash\":\"" + txHash + "\"}")
				.with(authentication(actor(userId))).with(csrf());
	}

	private String settledTxHash(String requestId) {
		return jdbc.sql("SELECT settle_tx_hash FROM studio_generate_jobs WHERE request_id = :id::uuid")
				.param("id", requestId).query(String.class).optional().orElse(null);
	}

	private String insertSucceededJob() {
		String requestId = UUID.randomUUID().toString();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, aspect,"
						+ " resolution, output_key, hold_amount, status, deadline_at, created_at, completed_at)"
						+ " VALUES (:rid::uuid, :uid, 'sdxl-base', '등대', '1:1', 1024, :key, :hold, 'SUCCEEDED',"
						+ " CURRENT_TIMESTAMP + interval '90 seconds', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
				.param("rid", requestId).param("uid", userId)
				.param("key", "studio/" + requestId + ".png")
				.param("hold", HOLD)
				.update();
		return requestId;
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
