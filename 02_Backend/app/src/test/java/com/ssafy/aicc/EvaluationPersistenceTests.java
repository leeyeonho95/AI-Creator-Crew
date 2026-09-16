package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/**
 * V6·V7 마이그레이션이 적용되고 CHECK·unique·FK가 잘못된 행을 거부하는지 확인한다.
 * PostgreSQL은 제약 위반 뒤 같은 트랜잭션을 더 쓰지 못하므로 위반 하나당 테스트 하나다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class EvaluationPersistenceTests {

	@Autowired
	private JdbcClient jdbc;

	@Test
	void appliesEvaluationMigrationsExactlyOnce() {
		List<String> versions = jdbc.sql("""
				SELECT version FROM flyway_schema_history
				WHERE success = true AND version IN ('6', '7')
				ORDER BY installed_rank
				""")
				.query(String.class)
				.list();

		assertThat(versions).containsExactly("6", "7");
		assertThat(jdbc.sql("SELECT nextval('reward_claim_id_seq')").query(Long.class).single()).isPositive();
		assertThat(jdbc.sql("SELECT nextval('vote_processing_seq')").query(Long.class).single()).isPositive();
	}

	@Test
	void storesSelectedVoteWithRatingHistory() {
		Fixture f = fixture();
		long sequence = jdbc.sql("SELECT nextval('vote_processing_seq')").query(Long.class).single();
		long voteId = insertVote(f, f.artworkA, "SELECTED", sequence, EvaluationFixtures.hexToken());
		jdbc.sql("""
				INSERT INTO rating_history (vote_id, artwork_id, rating_before_milli, rating_after_milli, rating_delta_milli,
				                            outcome, k_factor_milli, match_count_before, algorithm_version, processing_sequence)
				VALUES (:voteId, :artworkId, 1000000, 1016000, 16000, 'WIN', 32000, 0, 'elo-int-v1', :sequence)
				""")
				.param("voteId", voteId).param("artworkId", f.artworkA).param("sequence", sequence)
				.update();
		EvaluationFixtures.insertRating(jdbc, f.artworkA, 1_016_000L, 1, 0);

		assertThat(jdbc.sql("SELECT COUNT(*) FROM votes WHERE play_session_id = :s").param("s", f.sessionId)
				.query(Long.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT rating_milli FROM artwork_ratings WHERE artwork_id = :a").param("a", f.artworkA)
				.query(Long.class).single()).isEqualTo(1_016_000L);
	}

	@Test
	void rejectsVoteBetweenTheSameArtwork() {
		Fixture f = fixture();
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id, artwork_b_id, selected_artwork_id,
				                   result, pair_token_hash, processing_sequence, voted_at)
				VALUES (:s, :voter, :style, :a, :a, :a, 'SELECTED', :token, 1, CURRENT_TIMESTAMP)
				""")
				.param("s", f.sessionId).param("voter", f.voterId).param("style", f.styleTagId)
				.param("a", f.artworkA).param("token", EvaluationFixtures.hexToken()).update())
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_votes_distinct_artworks");
	}

	@Test
	void rejectsSelectedVoteWithoutSelection() {
		Fixture f = fixture();
		assertThatThrownBy(() -> insertVote(f, null, "SELECTED", 1L, EvaluationFixtures.hexToken()))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_votes_selection");
	}

	@Test
	void rejectsSelectionOutsideThePair() {
		Fixture f = fixture();
		long stranger = EvaluationFixtures.insertActiveArtwork(jdbc, f.creatorId, f.styleTagId);
		assertThatThrownBy(() -> insertVote(f, stranger, "SELECTED", 1L, EvaluationFixtures.hexToken()))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_votes_selection");
	}

	@Test
	void rejectsSkippedVoteWithProcessingSequence() {
		Fixture f = fixture();
		assertThatThrownBy(() -> insertVote(f, null, "SKIPPED", 1L, EvaluationFixtures.hexToken()))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_votes_selection");
	}

	@Test
	void rejectsDuplicatePairToken() {
		Fixture f = fixture();
		String token = EvaluationFixtures.hexToken();
		insertVote(f, f.artworkA, "SELECTED", 1L, token);
		assertThatThrownBy(() -> insertVote(f, f.artworkB, "SELECTED", 2L, token))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("uk_votes_pair_token_hash");
	}

	@Test
	void rejectsMalformedPairTokenHash() {
		Fixture f = fixture();
		assertThatThrownBy(() -> insertVote(f, f.artworkA, "SELECTED", 1L, "not-a-hash"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_votes_pair_token_hash_format");
	}

	@Test
	void rejectsNegativeRating() {
		Fixture f = fixture();
		assertThatThrownBy(() -> EvaluationFixtures.insertRating(jdbc, f.artworkA, -1L, 0, 0))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_artwork_ratings_non_negative");
	}

	@Test
	void rejectsRatingCountsThatDoNotAddUp() {
		Fixture f = fixture();
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count, algorithm_version)
				VALUES (:a, 1000000, 3, 2, 4, 'elo-int-v1')
				""").param("a", f.artworkA).update())
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_artwork_ratings_counts");
	}

	@Test
	void rejectsHistoryDeltaMismatch() {
		Fixture f = fixture();
		long voteId = insertVote(f, f.artworkA, "SELECTED", 1L, EvaluationFixtures.hexToken());
		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO rating_history (vote_id, artwork_id, rating_before_milli, rating_after_milli, rating_delta_milli,
				                            outcome, k_factor_milli, match_count_before, algorithm_version, processing_sequence)
				VALUES (:voteId, :artworkId, 1000000, 1016000, 15000, 'WIN', 32000, 0, 'elo-int-v1', 1)
				""").param("voteId", voteId).param("artworkId", f.artworkA).update())
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_rating_history_delta");
	}

	@Test
	void rejectsCompletedSessionWithoutFinishedAt() {
		Fixture f = fixture();
		assertThatThrownBy(() -> jdbc.sql("UPDATE play_sessions SET status = 'COMPLETED' WHERE id = :id")
				.param("id", f.sessionId).update())
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ck_play_sessions_finished_at");
	}

	private long insertVote(Fixture f, Long selected, String result, Long sequence, String token) {
		return jdbc.sql("""
				INSERT INTO votes (play_session_id, voter_id, style_tag_id, artwork_a_id, artwork_b_id, selected_artwork_id,
				                   result, pair_token_hash, processing_sequence, response_time_ms, voted_at)
				VALUES (:s, :voter, :style, :a, :b, :selected, :result, :token, :sequence, 2140, CURRENT_TIMESTAMP)
				RETURNING id
				""")
				.param("s", f.sessionId).param("voter", f.voterId).param("style", f.styleTagId)
				.param("a", f.artworkA).param("b", f.artworkB).param("selected", selected)
				.param("result", result).param("token", token).param("sequence", sequence)
				.query(Long.class)
				.single();
	}

	private Fixture fixture() {
		long voterId = EvaluationFixtures.insertUser(jdbc, "voter-" + System.nanoTime() % 1_000);
		long creatorId = EvaluationFixtures.insertUser(jdbc, "maker-" + System.nanoTime() % 1_000);
		long styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-1");
		long a = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		long b = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		long sessionId = EvaluationFixtures.insertPlaySession(jdbc, voterId, styleTagId);
		return new Fixture(voterId, creatorId, styleTagId, a, b, sessionId);
	}

	private record Fixture(long voterId, long creatorId, long styleTagId, long artworkA, long artworkB, long sessionId) {
	}
}
