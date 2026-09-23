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

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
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
	private BlockchainRemoteClient blockchain;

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
		jdbc.sql("UPDATE play_sessions SET reward_dispatched_at = now() WHERE reward_claim_id IS NOT NULL"
				+ " AND reward_dispatched_at IS NULL").update();
		jdbc.sql("UPDATE game_sessions SET reward_dispatched_at = now() WHERE reward_claim_id IS NOT NULL"
				+ " AND reward_dispatched_at IS NULL").update();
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

		doReturn(snapshot("REQUESTED")).when(blockchain).session(anyLong(), anyLong(), anyString(), anyInt());
		reconciler.reconcile();

		assertThat(sessionDispatched(claimId)).isTrue();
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
		verify(blockchain, times(1)).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	@Test
	void doesNotSendAClaimWithheldBySanction() {
		long claimId = finishedSession(4);

		sessionRewards.withheld(claimId);
		reconciler.reconcile();

		assertThat(sessionDispatched(claimId)).isTrue();
		verify(blockchain, never()).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	/** 완료 때는 멀쩡했는데 재전송 전에 제재됐다. 그때 기준으로 보류한다 */
	@Test
	void checksTheSanctionAgainBeforeResending() {
		long claimId = finishedSession(4);
		when(eligibility.isRewardBlocked(userId)).thenReturn(true);

		reconciler.reconcile();

		assertThat(sessionDispatched(claimId)).isTrue();
		verify(blockchain, never()).session(anyLong(), anyLong(), anyString(), anyInt());
	}

	@Test
	void recordsAClaimWithoutAWalletAsDone() {
		jdbc.sql("UPDATE users SET wallet_address = NULL WHERE id = :id").param("id", userId).update();
		long claimId = finishedSession(4);

		assertThat(sessionRewards.requestSessionReward(claimId, userId, 4).withheldReason())
				.isEqualTo(RewardOutcome.WALLET_NOT_LINKED);
		assertThat(sessionDispatched(claimId)).isTrue();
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
		reconciler.reconcile();

		assertThat(gameDispatched(claimId)).isTrue();
		verify(blockchain, times(2)).game(eq(claimId), eq(userId), eq(WALLET), eq(7));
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

	private boolean sessionDispatched(long claimId) {
		return jdbc.sql("SELECT reward_dispatched_at IS NOT NULL FROM play_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(Boolean.class).single();
	}

	private boolean gameDispatched(long claimId) {
		return jdbc.sql("SELECT reward_dispatched_at IS NOT NULL FROM game_sessions WHERE reward_claim_id = :c")
				.param("c", claimId).query(Boolean.class).single();
	}

	private static RequestSnapshot snapshot(String status) {
		return new RequestSnapshot("reward:x", "SESSION_REWARD", "REWARD_CLAIM", "1", status, true,
				null, null, null, 0, null);
	}
}
