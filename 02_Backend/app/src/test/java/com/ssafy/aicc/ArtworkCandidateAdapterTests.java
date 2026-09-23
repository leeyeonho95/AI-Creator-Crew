package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;
import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;

/**
 * 실제 DB에서 후보와 작품 요약을 읽는 어댑터가 gallery의 공개 조건과 Rating 초기값을 지키는지 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class ArtworkCandidateAdapterTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private PairCandidateSource candidateSource;

	@Autowired
	private ArtworkSummaryLookup summaryLookup;

	@Test
	void returnsOnlyPublicWorksOfTheStyleWithRatingDefaults() {
		long creator = EvaluationFixtures.insertUser(jdbc, "cand-maker");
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
		long creator = EvaluationFixtures.insertUser(jdbc, "sum-maker");
		jdbc.sql("UPDATE users SET is_mentor = true WHERE id = :id").param("id", creator).update();
		long style1 = EvaluationFixtures.styleTagId(jdbc, "style-1");
		long visible = EvaluationFixtures.insertActiveArtwork(jdbc, creator, style1);
		long hidden = EvaluationFixtures.insertArtwork(jdbc, creator, style1, "ACTIVE", true);

		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(List.of(visible, hidden, 999_999L));

		assertThat(summaries).containsOnlyKeys(visible);
		ArtworkSummary summary = summaries.get(visible);
		assertThat(summary.creatorId()).isEqualTo(creator);
		assertThat(summary.creatorNickname()).isEqualTo("sum-maker");
		assertThat(summary.creatorIsMentor()).isTrue();
		assertThat(summary.styleTagId()).isEqualTo(style1);
		assertThat(summary.width()).isEqualTo(1024);
		assertThat(summary.height()).isEqualTo(1024);
		assertThat(summary.mediumUrl()).startsWith("http").contains("works/fixture/");
		assertThat(summaryLookup.findByIds(List.of())).isEmpty();
	}
}
