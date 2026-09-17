package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.evaluation.application.VotePickCommand;
import com.ssafy.aicc.evaluation.application.VotePickResult;
import com.ssafy.aicc.evaluation.application.VotePickService;
import com.ssafy.aicc.evaluation.domain.RatingOutcome;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * 두 작품 중 하나를 고른 선택이 DB에 저장되고 양쪽 Rating이 갱신되는지 확인한다.
 * Redis 세션과 PostgreSQL을 모두 쓰므로 Testcontainers 통합 테스트다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class VotePickIntegrationTests {

	private static final Instant NOW = Instant.parse("2026-09-16T01:00:00Z");
	private static final long INITIAL_RATING = 1_000_000L;

	@Autowired
	private VotePickService votePickService;

	@Autowired
	private PlaySessionStore sessionStore;

	@Autowired
	private JdbcClient jdbc;

	private long voterId;
	private long creatorId;
	private long styleTagId;
	private long artworkA;
	private long artworkB;

	@BeforeEach
	void seedArtworks() {
		voterId = EvaluationFixtures.insertUser(jdbc, "pv-" + counter());
		creatorId = EvaluationFixtures.insertUser(jdbc, "pc-" + counter());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-1");
		artworkA = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		artworkB = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
	}

	@AfterEach
	void removeSeeded() {
		jdbc.sql("DELETE FROM rating_history WHERE artwork_id IN (:a, :b)").param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM votes WHERE voter_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN (:a, :b)").param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", creatorId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:v, :c)").param("v", voterId).param("c", creatorId).update();
	}

	@Test
	void savesVoteAndUpdatesBothRatingsOnFirstPick() {
		Session session = startSessionWithPair();

		VotePickResult result = votePickService.pick(command(session, artworkA));

		assertThat(result.idempotent()).isFalse();
		assertThat(result.donePairs()).isEqualTo(1);
		assertThat(result.winner().artworkId()).isEqualTo(artworkA);
		assertThat(result.winner().outcome()).isEqualTo(RatingOutcome.WIN);
		// 동급 첫 경기이므로 K 32000의 절반씩 움직인다.
		assertThat(result.winner().ratingDeltaMilli()).isEqualTo(16_000L);
		assertThat(result.loser().ratingDeltaMilli()).isEqualTo(-16_000L);
		assertThat(result.winner().kFactorMilli()).isEqualTo(32_000L);

		assertThat(ratingOf(artworkA)).isEqualTo(INITIAL_RATING + 16_000L);
		assertThat(ratingOf(artworkB)).isEqualTo(INITIAL_RATING - 16_000L);
		assertThat(countsOf(artworkA)).containsExactly(1L, 0L, 1L);
		assertThat(countsOf(artworkB)).containsExactly(0L, 1L, 1L);

		// 첫 pick에서 세션 행이 만들어진다.
		assertThat(jdbc.sql("SELECT completed_pairs FROM play_sessions WHERE session_key = :k")
				.param("k", session.sessionId()).query(Long.class).single()).isEqualTo(1);
		assertThat(historyCount(result.voteId())).isEqualTo(2);
		assertThat(jdbc.sql("SELECT gold_standard FROM votes WHERE id = :id")
				.param("id", result.voteId()).query(Boolean.class).single()).isFalse();
		assertThat(jdbc.sql("SELECT response_time_ms FROM votes WHERE id = :id")
				.param("id", result.voteId()).query(Integer.class).single()).isEqualTo(2_140);

		// Redis Pair는 소비되어 사라진다.
		assertThat(sessionStore.findPair(session.pairId())).isEmpty();
	}

	@Test
	void treatsTheSameSelectionAsTheSameVote() {
		Session session = startSessionWithPair();
		VotePickResult first = votePickService.pick(command(session, artworkB));

		VotePickResult again = votePickService.pick(command(session, artworkB));

		assertThat(again.idempotent()).isTrue();
		assertThat(again.voteId()).isEqualTo(first.voteId());
		assertThat(again.donePairs()).isEqualTo(1);
		assertThat(again.winner()).isNull();
		assertThat(voteCount()).isEqualTo(1);
		assertThat(ratingOf(artworkB)).isEqualTo(INITIAL_RATING + 16_000L);
	}

	@Test
	void rejectsADifferentSelectionForTheSamePair() {
		Session session = startSessionWithPair();
		votePickService.pick(command(session, artworkA));

		assertThatThrownBy(() -> votePickService.pick(command(session, artworkB)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.PAIR_ALREADY_ANSWERED);
		assertThat(voteCount()).isEqualTo(1);
	}

	@Test
	void rejectsUnknownPairAndForeignSession() {
		Session session = startSessionWithPair();

		assertThatThrownBy(() -> votePickService.pick(new VotePickCommand(
						session.sessionId(), voterId, "unknown-pair-id", artworkA, 100)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.PAIR_EXPIRED);

		Session other = startSessionWithPair();
		assertThatThrownBy(() -> votePickService.pick(new VotePickCommand(
						other.sessionId(), voterId, session.pairId(), artworkA, 100)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.INVALID_PAIR_SELECTION);
	}

	@Test
	void rejectsWinnerOutsideThePair() {
		Session session = startSessionWithPair();
		long stranger = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);

		assertThatThrownBy(() -> votePickService.pick(command(session, stranger)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.INVALID_PAIR_SELECTION);
	}

	@Test
	void rejectsAConsumedPairResubmittedFromAnotherSession() {
		Session session = startSessionWithPair();
		votePickService.pick(command(session, artworkA));
		// 첫 제출로 Redis Pair는 사라졌다. 이 상태에서 다른 세션이 같은 pairId를 보내면
		// Pair가 남아 있을 때와 같은 오류여야 한다. 멱등 응답이 나가면 안 된다.
		Session other = startSessionWithPair();

		assertThatThrownBy(() -> votePickService.pick(new VotePickCommand(
						other.sessionId(), voterId, session.pairId(), artworkA, 100)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.INVALID_PAIR_SELECTION);
	}

	@Test
	void rejectsExpiredSession() {
		assertThatThrownBy(() -> votePickService.pick(new VotePickCommand(
						"no-such-session", voterId, "some-pair", artworkA, 100)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.VOTE_SESSION_EXPIRED);
	}

	@Test
	void rejectsCompletedSession() {
		Session session = startSessionWithPair();
		sessionStore.complete(session.sessionId());

		assertThatThrownBy(() -> votePickService.pick(command(session, artworkA)))
				.isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(EvaluationErrorCode.VOTE_SESSION_COMPLETED);
	}

	@Test
	void countsEveryPickExactlyOnceWhenTheSamePairIsSubmittedConcurrently() throws Exception {
		Session session = startSessionWithPair();
		CountDownLatch gate = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			List<CompletableFuture<Boolean>> submissions = List.of(
					pickAsync(session, gate, executor), pickAsync(session, gate, executor));
			gate.countDown();

			// 하나는 저장하고 하나는 재전송으로 흡수된다. 어느 쪽이 먼저든 결과는 같다.
			assertThat(submissions).extracting(CompletableFuture::join).containsExactlyInAnyOrder(false, true);
			assertThat(voteCount()).isEqualTo(1);
			assertThat(countsOf(artworkA)).containsExactly(1L, 0L, 1L);
			assertThat(ratingOf(artworkA)).isEqualTo(INITIAL_RATING + 16_000L);
		} finally {
			executor.shutdown();
			assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	void appliesSecondMatchOnTopOfTheStoredRating() {
		Session first = startSessionWithPair();
		votePickService.pick(command(first, artworkA));
		Session second = startSessionWithPair();

		VotePickResult result = votePickService.pick(command(second, artworkA));

		// 1016점 vs 984점, 32점 차이의 기대승률 54.59%로 승자는 +14530.
		assertThat(result.winner().ratingBeforeMilli()).isEqualTo(INITIAL_RATING + 16_000L);
		assertThat(result.winner().ratingDeltaMilli()).isEqualTo(14_530L);
		assertThat(result.winner().matchCountAfter()).isEqualTo(2);
		assertThat(ratingOf(artworkA)).isEqualTo(1_030_530L);
		assertThat(ratingOf(artworkB)).isEqualTo(969_470L);
		assertThat(countsOf(artworkA)).containsExactly(2L, 0L, 2L);

		// 처리 순서는 이력에도 남는다.
		List<Long> sequences = jdbc.sql("SELECT processing_sequence FROM rating_history WHERE artwork_id = :id ORDER BY processing_sequence")
				.param("id", artworkA).query(Long.class).list();
		assertThat(sequences).hasSize(2);
		assertThat(sequences.get(0)).isLessThan(sequences.get(1));
	}

	private CompletableFuture<Boolean> pickAsync(Session session, CountDownLatch gate, ExecutorService executor) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				gate.await();
				return votePickService.pick(command(session, artworkA)).idempotent();
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(exception);
			}
		}, executor);
	}

	private VotePickCommand command(Session session, long winnerArtworkId) {
		return new VotePickCommand(session.sessionId(), voterId, session.pairId(), winnerArtworkId, 2_140);
	}

	/** 세션과 Pair 하나를 Redis에 만든다. 추첨기를 거치지 않고 두 작품을 직접 지정한다. */
	private Session startSessionWithPair() {
		PlaySessionState state = PlaySessionState.start(voterId, styleTagId, PlayMode.RECOMMENDED, 10, NOW);
		sessionStore.create(state);
		List<IssuedPair> issued = sessionStore
				.issue(state.sessionId(), List.of(new DrawnPair(artworkA, artworkB, false, GapBand.NEAR, 0)))
				.issued();
		assertThat(issued).hasSize(1);
		return new Session(state.sessionId(), issued.get(0).pairId());
	}

	private long ratingOf(long artworkId) {
		return jdbc.sql("SELECT rating_milli FROM artwork_ratings WHERE artwork_id = :id")
				.param("id", artworkId).query(Long.class).single();
	}

	/** wins, losses, comparison_count 순서. */
	private List<Long> countsOf(long artworkId) {
		return jdbc.sql("SELECT wins, losses, comparison_count FROM artwork_ratings WHERE artwork_id = :id")
				.param("id", artworkId)
				.query((rs, rowNum) -> List.of(rs.getLong(1), rs.getLong(2), rs.getLong(3)))
				.single();
	}

	private long voteCount() {
		return jdbc.sql("SELECT COUNT(*) FROM votes WHERE voter_id = :id").param("id", voterId)
				.query(Long.class).single();
	}

	private long historyCount(long voteId) {
		return jdbc.sql("SELECT COUNT(*) FROM rating_history WHERE vote_id = :id").param("id", voteId)
				.query(Long.class).single();
	}

	private static long counter() {
		return System.nanoTime() % 100_000;
	}

	private record Session(String sessionId, String pairId) {
	}
}
