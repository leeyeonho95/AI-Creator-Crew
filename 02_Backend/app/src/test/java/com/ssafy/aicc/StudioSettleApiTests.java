package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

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

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.application.TokenBalancePort;
import com.ssafy.aicc.studio.application.TokenSpendPort;

/**
 * `POST /api/studio/jobs/{jobId}/settle` — 생성 정산(설계 문서 9절 8단계).
 *
 * <p><b>여기가 토큰이 실제로 줄어드는 유일한 지점이다.</b> 이 경로가 없는 동안 생성은
 * 홀드만 잡고 30분 뒤 리퍼가 풀어 줬다 — 사실상 공짜였다.
 *
 * <p>체인은 띄우지 않는다. {@link TokenSpendPort} 가 영수증 판정을 담당하므로 그것만
 * 바꿔 끼우면 <b>큐도 체인도 없이</b> 이 경로의 판단을 전부 볼 수 있다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		// 확정기가 시험 중에 저절로 돌면 PENDING 을 만들어 두고 확인하는 사이에 확정해 버린다.
		"aicc.studio.reaper.enabled=false"
})
@AutoConfigureMockMvc
// **@Transactional 을 붙이지 않는다.** 붙이면 서비스가 시험과 같은 트랜잭션을 쓰게 되어
// 「거절되면 잡아 둔 해시가 남지 않는다」를 확인할 수 없다 — 롤백이 시험 끝에야 일어난다.
// 대신 만든 행을 직접 치운다.
class StudioSettleApiTests {

	/** 시험마다 다른 값이어야 한다. 롤백이 없으므로 유니크 인덱스가 시험 사이에도 먹는다. */
	private String tx;
	private String otherTx;

	private final List<Long> createdUsers = new java.util.ArrayList<>();

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private TokenSpendPort spends;

	@MockitoBean
	private TokenBalancePort balances;

	@org.junit.jupiter.api.BeforeEach
	void freshHashes() {
		String seed = UUID.randomUUID().toString().replace("-", "");
		tx = "0x" + seed + seed;
		otherTx = "0x" + seed.substring(0, 31) + "f" + seed;
	}

	/** 롤백이 없으니 직접 치운다. 남기면 다음 시험의 유니크·집계를 흔든다. */
	@org.junit.jupiter.api.AfterEach
	void cleanUp() {
		if (createdUsers.isEmpty()) return;
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id IN (:ids)")
				.param("ids", createdUsers).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", createdUsers).update();
		createdUsers.clear();
	}

	/** 영수증이 맞으면 확정된다. 홀드가 소비로 바뀌는 지점이다. */
	@Test
	void confirmsWhenTheBurnReceiptMatches() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.CONFIRMED);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.of(17));

		mockMvc.perform(settle(userId, jobId, tx))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"))
				.andExpect(jsonPath("$.data.balanceAfterSpend").value(17));

		assertThat(settledAt(jobId)).isNotNull();
		assertThat(settleTxHash(jobId)).isEqualTo(tx);
		// 홀드 금액을 그대로 넘긴다 — 1T 태우고 3T 짜리를 정산하지 못하게 하는 근거다.
		verify(spends).verify(eq(userId), eq(tx), eq(3));
	}

	/**
	 * 영수증이 아직 없으면 {@code PENDING} 이다.
	 *
	 * <p><b>해시는 잡아 둔다.</b> 확정될 때까지 비워 두면 같은 해시를 다른 잡에도 보고해
	 * 둘 다 통과시킬 수 있다 — 유니크 인덱스는 값이 들어가야 일한다.
	 */
	@Test
	void answersPendingButStillClaimsTheHash() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.PENDING);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.of(20));

		mockMvc.perform(settle(userId, jobId, tx))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("PENDING"));

		assertThat(settleTxHash(jobId)).isEqualTo(tx);
		assertThat(settledAt(jobId)).isNull();
	}

	/**
	 * <b>같은 해시를 두 잡에 쓸 수 없다.</b> 이 시험이 이 기능의 핵심이다.
	 *
	 * <p>막는 것은 애플리케이션이 아니라 유니크 인덱스다 — 두 탭에서 동시에 누르면
	 * 둘 다 「없음」을 보고 통과하므로 마지막 방어선은 DB 여야 한다.
	 */
	@Test
	void refusesATransactionAlreadyUsedByAnotherJob() throws Exception {
		long userId = user();
		UUID first = succeededJob(userId, 3);
		UUID second = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.CONFIRMED);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.of(10));

		mockMvc.perform(settle(userId, first, tx)).andExpect(status().isOk());

		mockMvc.perform(settle(userId, second, tx))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("CONFLICT"));
	}

	/** 같은 요청이 두 번 와도 같은 답이다. 화면이 재시도해도 안전해야 한다. */
	@Test
	void isIdempotentForTheSameTransaction() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.CONFIRMED);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.of(7));

		mockMvc.perform(settle(userId, jobId, tx)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));
		mockMvc.perform(settle(userId, jobId, tx)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));
	}

	/** 확정된 잡에 다른 해시를 들고 오면 막는다. 두 번 받을 수 없다. */
	@Test
	void refusesADifferentTransactionForASettledJob() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.CONFIRMED);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.of(7));

		mockMvc.perform(settle(userId, jobId, tx)).andExpect(status().isOk());
		mockMvc.perform(settle(userId, jobId, otherTx)).andExpect(status().isConflict());
	}

	/**
	 * 거절이면 아무것도 남지 않는다.
	 *
	 * <p>해시를 잡아 둔 채로 실패하면 그 잡은 영영 정산이 막힌다 — 사용자가 다시 서명해
	 * 보고할 수 있어야 한다.
	 */
	@Test
	void leavesNoClaimWhenTheReceiptIsRejected() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.REJECTED);

		mockMvc.perform(settle(userId, jobId, tx))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		assertThat(settleTxHash(jobId)).isNull();
	}

	/** 성공한 생성만 정산한다. 실패·만료는 홀드가 이미 풀렸고 받을 것이 없다. */
	@Test
	void refusesAJobThatDidNotSucceed() throws Exception {
		long userId = user();
		UUID jobId = job(userId, 3, "FAILED");

		mockMvc.perform(settle(userId, jobId, tx)).andExpect(status().isConflict());
	}

	/** 남의 잡은 없는 것과 같다. 존재 여부를 알려 줄 이유가 없다. */
	@Test
	void hidesSomeoneElsesJob() throws Exception {
		UUID jobId = succeededJob(user(), 3);

		mockMvc.perform(settle(user(), jobId, tx)).andExpect(status().isNotFound());
	}

	/** 해시 모양이 아니면 거절한다. 체인에 물어보기 전에 막는다. */
	@Test
	void rejectsAMalformedTransactionHash() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);

		mockMvc.perform(settle(userId, jobId, "0xnope"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	/**
	 * 대문자로 와도 같은 트랜잭션이다.
	 *
	 * <p>소문자로 내리지 않으면 <b>유니크 인덱스를 피해 두 번 정산된다</b> — 체인은 같은
	 * 트랜잭션인데 문자열만 다르기 때문이다.
	 */
	@Test
	void treatsAnUppercaseHashAsTheSameTransaction() throws Exception {
		long userId = user();
		UUID first = succeededJob(userId, 3);
		UUID second = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.CONFIRMED);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.of(10));

		mockMvc.perform(settle(userId, first, tx)).andExpect(status().isOk());
		// **같은 해시를 대문자로만 바꾼 것이다.** 다른 값이면 이 시험이 아무것도 안 잡는다.
		mockMvc.perform(settle(userId, second, "0x" + tx.substring(2).toUpperCase(java.util.Locale.ROOT)))
				.andExpect(status().isConflict());
	}

	/** 잔액을 모르면 null 이다. 0 으로 뭉개면 화면이 없는 문제를 띄운다. */
	@Test
	void reportsNullBalanceWhenTheChainIsUnknown() throws Exception {
		long userId = user();
		UUID jobId = succeededJob(userId, 3);
		when(spends.verify(anyLong(), anyString(), anyInt())).thenReturn(TokenSpendPort.Verdict.CONFIRMED);
		when(balances.balanceOf(userId)).thenReturn(OptionalLong.empty());

		mockMvc.perform(settle(userId, jobId, tx))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.balanceAfterSpend").doesNotExist());
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(post("/api/studio/jobs/{id}/settle", UUID.randomUUID()).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"txHash\":\"" + tx + "\"}"))
				.andExpect(status().isUnauthorized());
	}

	// ── 거들기 ────────────────────────────────────────────────

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder settle(
			long userId, UUID jobId, String txHash) {
		return post("/api/studio/jobs/{id}/settle", jobId)
				.with(authentication(actor(userId))).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"txHash\":\"" + txHash + "\"}");
	}

	private long user() {
		long id = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "정산-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		createdUsers.add(id);
		return id;
	}

	private UUID succeededJob(long userId, int hold) {
		return job(userId, hold, "SUCCEEDED");
	}

	private UUID job(long userId, int hold, String status) {
		UUID requestId = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO studio_generate_jobs (
				    request_id, user_id, model_id, prompt, negative, aspect, resolution,
				    output_key, status, hold_amount, deadline_at, completed_at, error_code
				)
				VALUES (:r, :u, 'sdxl-base', 'a cat', '', '1:1', 1024, :k, :s, :h,
				        CURRENT_TIMESTAMP + INTERVAL '90 seconds', CURRENT_TIMESTAMP, :e)""")
				.param("r", requestId).param("u", userId)
				.param("k", "works/" + userId + "/" + requestId + ".png")
				.param("s", status).param("h", hold)
				// ck_studio_jobs_failure_reason: FAILED 면 이유가 있어야 한다.
				.param("e", "FAILED".equals(status) ? "SD_ERROR" : null)
				.update();
		return requestId;
	}

	private java.time.Instant settledAt(UUID requestId) {
		return jdbc.sql("SELECT settled_at FROM studio_generate_jobs WHERE request_id = :r")
				.param("r", requestId).query(java.time.Instant.class).optional().orElse(null);
	}

	private String settleTxHash(UUID requestId) {
		return jdbc.sql("SELECT settle_tx_hash FROM studio_generate_jobs WHERE request_id = :r")
				.param("r", requestId).query(String.class).optional().orElse(null);
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
