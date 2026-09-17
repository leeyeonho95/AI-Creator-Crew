package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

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

import com.ssafy.aicc.evaluation.application.VotePickCommand;
import com.ssafy.aicc.evaluation.application.VotePickService;
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * 서로 다른 사용자가 같은 두 작품에 동시에 투표해도 Rating 갱신이 유실되지 않는지 확인한다.
 * 설계 문서 10절의 "두 스레드가 같은 두 작품에 동시 투표해도 comparison_count와 History 행 수가 정확하다"에 해당한다.
 *
 * <p>{@code VotePickIntegrationTests}의 동시 제출 테스트는 같은 pairId를 쓰므로 `pair_token_hash` unique가 흡수한다.
 * 여기서는 세션과 Pair가 서로 달라 unique가 관여하지 않고 `artwork_ratings` 행 잠금만이 정확성을 보장한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class VoteConcurrencyIntegrationTests {

	private static final Instant NOW = Instant.parse("2026-09-16T01:00:00Z");

	@Autowired
	private VotePickService votePickService;

	@Autowired
	private PlaySessionStore sessionStore;

	@Autowired
	private JdbcClient jdbc;

	private long voterOne;
	private long voterTwo;
	private long creatorId;
	private long styleTagId;
	private long artworkA;
	private long artworkB;

	@BeforeEach
	void seed() {
		voterOne = EvaluationFixtures.insertUser(jdbc, "cp1-" + tag());
		voterTwo = EvaluationFixtures.insertUser(jdbc, "cp2-" + tag());
		creatorId = EvaluationFixtures.insertUser(jdbc, "cpc-" + tag());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-1");
		artworkA = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		artworkB = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		// 두 Rating 행을 미리 만든다. 없으면 insertIfAbsent의 ON CONFLICT가 경쟁 트랜잭션의 커밋을 기다려
		// 트랜잭션 전체가 직렬화되고, 정작 검증하려던 행 잠금이 없어도 테스트가 통과한다.
		EvaluationFixtures.insertRating(jdbc, artworkA, 1_000_000L, 0, 0);
		EvaluationFixtures.insertRating(jdbc, artworkB, 1_000_000L, 0, 0);
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM rating_history WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM votes WHERE voter_id IN (:one, :two)")
				.param("one", voterOne).param("two", voterTwo).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id IN (:one, :two)")
				.param("one", voterOne).param("two", voterTwo).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", creatorId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:one, :two, :c)")
				.param("one", voterOne).param("two", voterTwo).param("c", creatorId).update();
	}

	@Test
	void appliesTwoConcurrentVotesOnTheSameArtworkPairWithoutLosingAnUpdate() throws Exception {
		VotePickCommand first = commandFor(voterOne);
		VotePickCommand second = commandFor(voterTwo);
		CountDownLatch gate = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			CompletableFuture<Long> one = pickAsync(first, gate, executor);
			CompletableFuture<Long> two = pickAsync(second, gate, executor);
			gate.countDown();
			assertThat(List.of(one.join(), two.join())).doesNotContainNull();

			// 순차 적용과 같은 결과여야 한다. 1회차 +16000, 2회차 +14530.
			assertThat(ratingOf(artworkA)).isEqualTo(1_030_530L);
			assertThat(ratingOf(artworkB)).isEqualTo(969_470L);
			assertThat(countsOf(artworkA)).containsExactly(2L, 0L, 2L);
			assertThat(countsOf(artworkB)).containsExactly(0L, 2L, 2L);
			assertThat(historyRows()).isEqualTo(4);
			assertThat(voteRows()).isEqualTo(2);

			// 두 이력의 before/after가 실제로 이어져야 한다(중간값 누락 없음).
			List<Long> befores = jdbc.sql("""
					SELECT rating_before_milli FROM rating_history
					WHERE artwork_id = :id ORDER BY processing_sequence
					""").param("id", artworkA).query(Long.class).list();
			assertThat(befores).containsExactly(1_000_000L, 1_016_000L);
		} finally {
			executor.shutdown();
			assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		}
	}

	private CompletableFuture<Long> pickAsync(VotePickCommand command, CountDownLatch gate, ExecutorService executor) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				gate.await();
				return votePickService.pick(command).voteId();
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(exception);
			}
		}, executor);
	}

	/** 사용자마다 별도 세션과 별도 Pair를 만든다. 두 Pair는 같은 두 작품을 가리킨다. */
	private VotePickCommand commandFor(long voterId) {
		PlaySessionState state = PlaySessionState.start(voterId, styleTagId, PlayMode.RECOMMENDED, 10, NOW);
		sessionStore.create(state);
		List<IssuedPair> issued = sessionStore
				.issue(state.sessionId(), List.of(new DrawnPair(artworkA, artworkB, false, GapBand.NEAR, 0)))
				.issued();
		assertThat(issued).hasSize(1);
		return new VotePickCommand(state.sessionId(), voterId, issued.get(0).pairId(), artworkA, 1_000);
	}

	private long ratingOf(long artworkId) {
		return jdbc.sql("SELECT rating_milli FROM artwork_ratings WHERE artwork_id = :id")
				.param("id", artworkId).query(Long.class).single();
	}

	private List<Long> countsOf(long artworkId) {
		return jdbc.sql("SELECT wins, losses, comparison_count FROM artwork_ratings WHERE artwork_id = :id")
				.param("id", artworkId)
				.query((rs, rowNum) -> List.of(rs.getLong(1), rs.getLong(2), rs.getLong(3)))
				.single();
	}

	private long historyRows() {
		return jdbc.sql("SELECT COUNT(*) FROM rating_history WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).query(Long.class).single();
	}

	private long voteRows() {
		return jdbc.sql("SELECT COUNT(*) FROM votes WHERE voter_id IN (:one, :two)")
				.param("one", voterOne).param("two", voterTwo).query(Long.class).single();
	}

	private static long tag() {
		return System.nanoTime() % 100_000;
	}
}
