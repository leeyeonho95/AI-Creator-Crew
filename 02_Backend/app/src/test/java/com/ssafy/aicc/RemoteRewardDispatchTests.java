package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.evaluation.reward.RewardRequestClient;
import com.ssafy.aicc.evaluation.reward.RewardRequestClient.RewardRequest;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.adapter.RemoteRewardDispatchReconciler;
import com.ssafy.aicc.evaluation.application.RewardEligibilityPort;
import com.ssafy.aicc.evaluation.application.RewardPort;
import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;
import com.ssafy.aicc.evaluation.game.GameRewardPort;

/**
 * 원격 모드의 투표·게임 보상 전달(MSA 1단계, 이슈 3).
 *
 * <p><b>Blockchain Service 가 죽어도 완료가 실패하지 않고, 보상도 사라지지 않는다.</b> 닿지 않으면
 * {@code REWARD_STATUS_UNKNOWN} 을 돌려주고 청구를 남겨 두며, reconciler 가 같은 claimId 로 다시 보낸다.
 * 영구 거절·지갑 없음·제재 보류는 다시 보내지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@SpringBootTest(properties = {
		"aicc.blockchain.remote.enabled=true",
		"aicc.blockchain.remote.base-url=http://localhost:1",
		"aicc.blockchain.remote.internal-key=test",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.mentoring-release.enabled=false",
		"aicc.blockchain.mentoring-refund.enabled=false",
		// 끝난 직후 것도 바로 다시 보게 한다. 스케줄은 테스트 중에 안 돌게 멀리 둔다
		"aicc.blockchain.reward-dispatch.grace=0s",
		"aicc.blockchain.reward-dispatch.reconciliation-delay=1h"
})
class RemoteRewardDispatchTests {

	private static final String WALLET = "0x5555555555555555555555555555555555550001";

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private RewardPort sessionRewards;

	@Autowired
	private GameRewardPort gameRewards;

	@Autowired
	private RemoteRewardDispatchReconciler reconciler;

	@MockitoBean
	private RewardRequestClient blockchain;

	@Autowired
	private org.springframework.test.web.servlet.MockMvc mockMvc;

	@MockitoBean
	private RewardEligibilityPort eligibility;

	private long userId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname, wallet_address) VALUES (:n, :w) RETURNING id")
				.param("n", "rd-" + UUID.randomUUID().toString().substring(0, 8))
				.param("w", WALLET)
				.query(Long.class).single();
		// 앞선 테스트가 남긴 청구가 reconciler 에 섞이지 않게 한다
		jdbc.sql("UPDATE play_sessions SET reward_status = 'DELIVERED', reward_dispatched_at = now()"
				+ " WHERE reward_claim_id IS NOT NULL AND reward_status = 'PENDING'").update();
		jdbc.sql("UPDATE game_sessions SET reward_status = 'DELIVERED', reward_dispatched_at = now()"
				+ " WHERE reward_claim_id IS NOT NULL AND reward_status = 'PENDING'").update();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM game_sessions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void keepsTheSessionClaimAndResendsItWhenTheServiceComesBack() {
		long claimId = finishedSession(4);
		when(blockchain.session(anyLong(), anyLong(), anyString(), anyInt()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));

		RewardOutcome outcome = sessionRewards.requestSessionReward(claimId, userId, 4);

		// 완료 화면은 모놀리스처럼 "확인 중"이다. 503 으로 완료를 막지 않는다
		assertThat(outcome.withheldReason()).isEqualTo(RewardOutcome.REWARD_STATUS_UNKNOWN);
		assertThat(sessionDispatched(claimId)).isFalse();
		// 첫 실패 뒤 1분은 다시 보내지 않는다(간격을 늘려 가며 재시도, 결정 #33)
		assertThat(sessionStatus(claimId)).isEqualTo("PENDING:1");
		reconciler.reconcile();
		verify(blockchain, times(1)).session(anyLong(), anyLong(), anyString(), anyInt());

		doReturn(snapshot("REQUESTED")).when(blockchain).session(anyLong(), anyLong(), anyString(), anyInt());
		makeDue("play_sessions", claimId);
		reconciler.reconcile();

		assertThat(sessionDispatched(claimId)).isTrue();
		assertThat(sessionStatus(claimId)).isEqualTo("DELIVERED:1");
		// 같은 claimId·금액으로 다시 보냈다 — 멱등키가 같아 한 번만 지급된다
		verify(blockchain, times(2)).session(eq(claimId), eq(userId), eq(WALLET), eq(4));
	}

	@Test
	void doesNotResendAPermanentlyRejectedClaim() {
		long claimId = finishedSession(4);
		when(blockchain.session(anyLong(), anyLong(), anyString(), anyInt()))
				.thenThrow(new BusinessException(CommonErrorCode.VALIDATION_FAILED));

		assertThat(sessionRewards.requestSessionReward(claimId, userId, 4).withheldReason())
				.isEqualTo(RewardOutcome.REWARD_FAILED);
		reconciler.reconcile();

		assertThat(sessionDispatched(claimId)).isTrue();
		// 운영 재처리 목록에 올라간다(전송 성공과 구별된다)
		assertThat(sessionStatus(claimId)).isEqualTo("FAILED:0");
		verify(blockchain, times(1)).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	@Test
	void doesNotSendAClaimWithheldBySanction() {
		long claimId = finishedSession(4);

		sessionRewards.withheld(claimId);
		reconciler.reconcile();

		assertThat(sessionDispatched(claimId)).isTrue();
		assertThat(sessionStatus(claimId)).isEqualTo("WITHHELD_SANCTION:0");
		verify(blockchain, never()).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	/** 완료 때는 멀쩡했는데 재전송 전에 제재됐다. 그때 기준으로 보류한다 */
	@Test
	void checksTheSanctionAgainBeforeResending() {
		long claimId = finishedSession(4);
		when(eligibility.isRewardBlocked(userId)).thenReturn(true);

		reconciler.reconcile();

		assertThat(sessionStatus(claimId)).isEqualTo("WITHHELD_SANCTION:0");
		verify(blockchain, never()).session(anyLong(), anyLong(), anyString(), anyInt());

		// 제재가 풀려도 보류된 청구는 자동으로 나가지 않는다
		when(eligibility.isRewardBlocked(userId)).thenReturn(false);
		reconciler.reconcile();
		verify(blockchain, never()).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	/** 게임도 재전송 전에 제재를 다시 본다(결정 #33) */
	@Test
	void checksTheSanctionAgainBeforeResendingAGame() {
		long claimId = finishedGame(7);
		when(eligibility.isRewardBlocked(userId)).thenReturn(true);

		reconciler.reconcile();

		assertThat(gameStatus(claimId)).isEqualTo("WITHHELD_SANCTION:0");
		verify(blockchain, never()).game(anyLong(), anyLong(), anyString(), anyInt());
	}

	/** 일시 장애가 약 24시간(30번) 이어지면 FAILED 로 닫아 운영 재처리 목록에 올린다 */
	@Test
	void closesTheClaimAfterTheLastRetry() {
		long claimId = finishedGame(7);
		jdbc.sql("UPDATE game_sessions SET reward_attempts = 29 WHERE reward_claim_id = :c").param("c", claimId).update();
		when(blockchain.game(anyLong(), anyLong(), anyString(), anyInt()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));

		reconciler.reconcile();

		assertThat(gameStatus(claimId)).isEqualTo("FAILED:30");
		assertThat(jdbc.sql("SELECT reward_last_error FROM game_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(String.class).single()).startsWith("RETRY_EXHAUSTED");
	}

	@Test
	void recordsAClaimWithoutAWalletAsDone() {
		jdbc.sql("UPDATE users SET wallet_address = NULL WHERE id = :id").param("id", userId).update();
		long claimId = finishedSession(4);

		assertThat(sessionRewards.requestSessionReward(claimId, userId, 4).withheldReason())
				.isEqualTo(RewardOutcome.WALLET_NOT_LINKED);
		assertThat(sessionDispatched(claimId)).isTrue();
		assertThat(sessionStatus(claimId)).isEqualTo("WALLET_NOT_LINKED:0");
	}

	@Test
	void keepsTheGameClaimAndResendsItWhenTheServiceComesBack() {
		long claimId = finishedGame(7);
		when(blockchain.game(anyLong(), anyLong(), anyString(), anyInt()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));

		assertThat(gameRewards.grant(claimId, userId, 7).withheldReason())
				.isEqualTo(RewardOutcome.REWARD_STATUS_UNKNOWN);
		assertThat(gameDispatched(claimId)).isFalse();

		doReturn(snapshot("CONFIRMED")).when(blockchain).game(anyLong(), anyLong(), anyString(), anyInt());
		makeDue("game_sessions", claimId);
		reconciler.reconcile();

		assertThat(gameDispatched(claimId)).isTrue();
		verify(blockchain, times(2)).game(eq(claimId), eq(userId), eq(WALLET), eq(7));
	}

	/**
	 * 운영 재처리(결정 #33): FAILED 청구를 관리자가 목록에서 보고 같은 claimId 로 다시 보낸다. Blockchain Service 에 없으면
	 * 다시 열어 재전송 worker 가 보내고, 이미 있으면 보내지 않고 전달로 닫는다. 실패가 아닌 청구는 409.
	 */
	@Test
	void letsAnAdminRequeueAFailedClaimWithTheSameClaimId() throws Exception {
		long claimId = finishedGame(7);
		jdbc.sql("UPDATE game_sessions SET reward_status = 'FAILED', reward_dispatched_at = now(),"
				+ " reward_last_error = 'RETRY_EXHAUSTED' WHERE reward_claim_id = :c").param("c", claimId).update();
		when(blockchain.find("reward:game:" + claimId)).thenReturn(java.util.Optional.empty());

		mockMvc.perform(get("/api/admin/rewards/failed").param("kind", "game").with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.claimId == " + claimId + ")].lastError").value("RETRY_EXHAUSTED"));
		mockMvc.perform(get("/api/admin/rewards/failed").param("kind", "game").with(authentication(member())))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/admin/rewards/game/{claimId}/retry", claimId).with(authentication(admin())).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.result").value("REQUEUED"));
		assertThat(gameStatus(claimId)).isEqualTo("PENDING:0");

		doReturn(snapshot("REQUESTED")).when(blockchain).game(anyLong(), anyLong(), anyString(), anyInt());
		reconciler.reconcile();
		assertThat(gameStatus(claimId)).isEqualTo("DELIVERED:0");
		verify(blockchain).game(eq(claimId), eq(userId), eq(WALLET), eq(7));

		// 끝난 청구는 다시 보낼 수 없다
		mockMvc.perform(post("/api/admin/rewards/game/{claimId}/retry", claimId).with(authentication(admin())).with(csrf()))
				.andExpect(status().isConflict());
		// 운영 목록은 상태별로 구별된다 — 전송 성공으로 보인다
		mockMvc.perform(get("/api/admin/rewards").param("kind", "game").param("status", "DELIVERED")
						.with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.claimId == " + claimId + ")].status").value("DELIVERED"));
	}

	/** 제재 보류는 재처리 대상이 아니다(자동으로도 수동으로도 나가지 않는다). Blockchain 을 확인할 수 없으면 503 */
	@Test
	void refusesToRetryAWithheldClaimAndReportsAnUnreachableBlockchain() throws Exception {
		long withheld = finishedSession(4);
		sessionRewards.withheld(withheld);
		mockMvc.perform(post("/api/admin/rewards/session/{claimId}/retry", withheld).with(authentication(admin())).with(csrf()))
				.andExpect(status().isConflict());
		mockMvc.perform(get("/api/admin/rewards").param("kind", "session").param("status", "WITHHELD_SANCTION")
						.with(authentication(admin())))
				.andExpect(jsonPath("$.data.items[?(@.claimId == " + withheld + ")].status").value("WITHHELD_SANCTION"));

		long failed = finishedSession(4);
		jdbc.sql("UPDATE play_sessions SET reward_status = 'FAILED', reward_dispatched_at = now()"
				+ " WHERE reward_claim_id = :c").param("c", failed).update();
		when(blockchain.find("reward:session:" + failed))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));
		mockMvc.perform(post("/api/admin/rewards/session/{claimId}/retry", failed).with(authentication(admin())).with(csrf()))
				.andExpect(status().isServiceUnavailable());
		assertThat(sessionStatus(failed)).isEqualTo("FAILED:0");
		mockMvc.perform(post("/api/admin/rewards/session/{claimId}/retry", failed).with(authentication(member())).with(csrf()))
				.andExpect(status().isForbidden());
	}

	@Test
	void closesAFailedClaimThatBlockchainAlreadyAcceptedInsteadOfResending() throws Exception {
		long claimId = finishedSession(4);
		jdbc.sql("UPDATE play_sessions SET reward_status = 'FAILED', reward_dispatched_at = now()"
				+ " WHERE reward_claim_id = :c").param("c", claimId).update();
		when(blockchain.find("reward:session:" + claimId)).thenReturn(java.util.Optional.of(snapshot("CONFIRMED")));

		mockMvc.perform(post("/api/admin/rewards/session/{claimId}/retry", claimId).with(authentication(admin())).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.result").value("ALREADY_ACCEPTED"))
				.andExpect(jsonPath("$.data.blockchainStatus").value("CONFIRMED"));
		assertThat(sessionStatus(claimId)).isEqualTo("DELIVERED:0");
		reconciler.reconcile();
		verify(blockchain, never()).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	private org.springframework.security.authentication.UsernamePasswordAuthenticationToken admin() {
		return new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
				new AdminArtworkReviewApiTests.TestPrincipal(userId), null,
				java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));
	}

	private org.springframework.security.authentication.UsernamePasswordAuthenticationToken member() {
		return new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
				new AdminArtworkReviewApiTests.TestPrincipal(userId), null,
				java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")));
	}

	// ── 거들기 ──────────────────────────────────────────────

	private long finishedSession(int pairs) {
		return jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode,"
						+ " target_pairs, completed_pairs, status, reward_claim_id, started_at, finished_at)"
						+ " VALUES (:key, :userId, :style, 'RECOMMENDED', :pairs, :pairs, 'COMPLETED',"
						+ " nextval('reward_claim_id_seq'), now() - interval '5 minutes', now() - interval '3 minutes')"
						+ " RETURNING reward_claim_id")
				.param("key", UUID.randomUUID().toString())
				.param("userId", userId)
				.param("style", EvaluationFixtures.styleTagId(jdbc, "style-1"))
				.param("pairs", pairs)
				.query(Long.class).single();
	}

	private long finishedGame(int tokens) {
		return jdbc.sql("INSERT INTO game_sessions (game_key, user_id, kind, total_questions, correct_count,"
						+ " earned_tokens, reward_claim_id, finished_at)"
						+ " VALUES (:key, :userId, 'RATING', 5, 3, :tokens, nextval('reward_claim_id_seq'),"
						+ " now() - interval '3 minutes') RETURNING reward_claim_id")
				.param("key", UUID.randomUUID().toString())
				.param("userId", userId)
				.param("tokens", tokens)
				.query(Long.class).single();
	}

	private void makeDue(String table, long claimId) {
		jdbc.sql("UPDATE " + table + " SET reward_next_attempt_at = now() - interval '1 second'"
				+ " WHERE reward_claim_id = :c").param("c", claimId).update();
	}

	private String sessionStatus(long claimId) {
		return jdbc.sql("SELECT reward_status || ':' || reward_attempts FROM play_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(String.class).single();
	}

	private String gameStatus(long claimId) {
		return jdbc.sql("SELECT reward_status || ':' || reward_attempts FROM game_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(String.class).single();
	}

	private boolean sessionDispatched(long claimId) {
		return jdbc.sql("SELECT reward_dispatched_at IS NOT NULL FROM play_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(Boolean.class).single();
	}

	private boolean gameDispatched(long claimId) {
		return jdbc.sql("SELECT reward_dispatched_at IS NOT NULL FROM game_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(Boolean.class).single();
	}

	private static RewardRequest snapshot(String status) {
		return new RewardRequest("reward:x", status, null);
	}
}
