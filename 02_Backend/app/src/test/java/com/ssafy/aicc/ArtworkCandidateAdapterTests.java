package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;
import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;

/**
 * 실제 DB에서 후보와 작품 요약을 읽는 어댑터가 gallery의 공개 조건과 Rating 초기값을 지키는지 확인한다.
 *
 * <p><b>롤백 트랜잭션으로 돌리지 않는다.</b> 4단계부터 어댑터는 Evaluation 후보 읽기 모델을 읽고, 읽기 모델은 커밋 때
 * 나오는 작품 이벤트로 채워진다(V37·V43). 커밋하지 않으면 이벤트가 없어 운영과 다른 상태를 보게 된다. 대신 만든 행을
 * 끝에 지운다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ArtworkCandidateAdapterTests {

	private final List<Long> users = new ArrayList<>();

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private PairCandidateSource candidateSource;

	@Autowired
	private ArtworkSummaryLookup summaryLookup;

	@AfterEach
	void cleanUp() {
		for (long user : users) {
			List<Long> artworks = jdbc.sql("SELECT id FROM artworks WHERE creator_id = :id").param("id", user)
					.query(Long.class).list();
			for (long artwork : artworks) {
				jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id = :id").param("id", artwork).update();
				jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artwork).update();
				jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(artwork)).update();
				jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", artwork).update();
				jdbc.sql("DELETE FROM evaluation.candidate_artworks WHERE artwork_id = :id").param("id", artwork).update();
			}
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", user).update();
		}
	}

	private long user(String prefix) {
		long id = EvaluationFixtures.insertUser(jdbc, prefix + UUID.randomUUID().toString().substring(0, 6));
		users.add(id);
		return id;
	}

	@Test
	void returnsOnlyPublicWorksOfTheStyleWithRatingDefaults() {
		long creator = user("cand-");
		long style1 = EvaluationFixtures.styleTagId(jdbc, "style-1");
		long style2 = EvaluationFixtures.styleTagId(jdbc, "style-2");
		long fresh = EvaluationFixtures.insertActiveArtwork(jdbc, creator, style1);
		long rated = EvaluationFixtures.insertActiveArtwork(jdbc, creator, style1);
		EvaluationFixtures.insertRating(jdbc, rated, 1_234_000L, 3, 2);
		EvaluationFixtures.insertArtwork(jdbc, creator, style1, "ACTIVE", true);
		EvaluationFixtures.insertArtwork(jdbc, creator, style1, "UPLOAD_PENDING", false);
		EvaluationFixtures.insertArtwork(jdbc, creator, style1, "WITHDRAWN", false);
		EvaluationFixtures.insertActiveArtwork(jdbc, creator, style2);

		List<PairCandidate> candidates = candidateSource.candidates(style1).stream()
				.filter(candidate -> candidate.creatorId() == creator)
				.toList();

		assertThat(candidates).extracting(PairCandidate::artworkId).containsExactly(fresh, rated);
		PairCandidate freshCandidate = candidates.get(0);
		assertThat(freshCandidate.ratingMilli()).isEqualTo(1_000_000L);
		assertThat(freshCandidate.matchCount()).isZero();
		assertThat(freshCandidate.createdAt()).isNotNull();
		PairCandidate ratedCandidate = candidates.get(1);
		assertThat(ratedCandidate.ratingMilli()).isEqualTo(1_234_000L);
		assertThat(ratedCandidate.matchCount()).isEqualTo(5);
	}

	@Test
	void summarizesPublicWorksWithCreatorAndFreshImageUrl() {
		long creator = user("sum-");
		jdbc.sql("UPDATE users SET is_mentor = true WHERE id = :id").param("id", creator).update();
		long style1 = EvaluationFixtures.styleTagId(jdbc, "style-1");
		long visible = EvaluationFixtures.insertActiveArtwork(jdbc, creator, style1);
		long hidden = EvaluationFixtures.insertArtwork(jdbc, creator, style1, "ACTIVE", true);

		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(List.of(visible, hidden, 999_999L));

		assertThat(summaries).containsOnlyKeys(visible);
		ArtworkSummary summary = summaries.get(visible);
		assertThat(summary.creatorId()).isEqualTo(creator);
		assertThat(summary.creatorNickname()).startsWith("sum-");
		assertThat(summary.creatorIsMentor()).isTrue();
		assertThat(summary.styleTagId()).isEqualTo(style1);
		assertThat(summary.width()).isEqualTo(1024);
		assertThat(summary.height()).isEqualTo(1024);
		assertThat(summary.mediumUrl()).startsWith("http").contains("works/fixture/");
		assertThat(summaryLookup.findByIds(List.of())).isEmpty();
	}
}
