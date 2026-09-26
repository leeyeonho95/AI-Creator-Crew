package com.ssafy.aicc;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * `GET /api/works/{workId}/rating`(api.md 3.1). 공개 endpoint이므로 인증 없이 확인한다.
 * 핵심은 경기 수 경계(10회, 20회)에서 공개 범위가 표대로 바뀌는지다(RTG-02, RTG-04).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WorkRatingApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long creatorId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		creatorId = EvaluationFixtures.insertUser(jdbc, "rc-" + counter());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-1");
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("""
				DELETE FROM artwork_ratings WHERE artwork_id IN (
					SELECT id FROM artworks WHERE creator_id = :id
				)
				""").param("id", creatorId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", creatorId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	/** `artwork_ratings` 행이 없는 작품. 행 없음과 0회는 같은 상태다. 조회가 행을 만들지도 않는다. */
	@Test
	void reportsAWorkWithoutAnyMatchAsMeasuring() throws Exception {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);

		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.artworkId").value(String.valueOf(artworkId)))
				.andExpect(jsonPath("$.data.rating").value(nullValue()))
				.andExpect(jsonPath("$.data.winRate").value(nullValue()))
				.andExpect(jsonPath("$.data.tier").value(nullValue()))
				.andExpect(jsonPath("$.data.matchCount").value(0))
				.andExpect(jsonPath("$.data.wins").value(0))
				.andExpect(jsonPath("$.data.losses").value(0))
				.andExpect(jsonPath("$.data.measuring").value(true))
				.andExpect(jsonPath("$.data.rankEligible").value(false))
				.andExpect(jsonPath("$.data.algorithmVersion").value("elo-int-v1"));

		org.assertj.core.api.Assertions.assertThat(
				jdbc.sql("SELECT COUNT(*) FROM artwork_ratings WHERE artwork_id = :id")
						.param("id", artworkId).query(Long.class).single())
				.isZero();
	}

	/** 9회는 아직 측정 중. 경계 바로 아래다. */
	@Test
	void hidesTheRatingBelowTenMatches() throws Exception {
		long artworkId = artworkWith(1_284_000L, 6, 3);

		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(9))
				.andExpect(jsonPath("$.data.rating").value(nullValue()))
				.andExpect(jsonPath("$.data.winRate").value(nullValue()))
				.andExpect(jsonPath("$.data.tier").value(nullValue()))
				.andExpect(jsonPath("$.data.measuring").value(true))
				.andExpect(jsonPath("$.data.rankEligible").value(false));
	}

	/** 10회부터 점수·승률·티어가 공개되지만 랭킹 자격은 아직 없다. */
	@Test
	void revealsTheRatingFromTenMatchesButNotRankEligible() throws Exception {
		long artworkId = artworkWith(1_284_567L, 7, 3);

		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(10))
				// 1284567 밀리 → 0 방향 절단으로 1284점
				.andExpect(jsonPath("$.data.rating").value(1284))
				.andExpect(jsonPath("$.data.winRate").value(0.7))
				.andExpect(jsonPath("$.data.tier").value("GOLD"))
				.andExpect(jsonPath("$.data.measuring").value(false))
				// 공개 기준과 랭킹 기준이 같은 수다(2026-09-23). 점수가 열리면 자격도 열린다
				.andExpect(jsonPath("$.data.rankEligible").value(true));
	}

	/** 한 판 모자라면 아직 랭킹에 못 오른다. 경계 바로 아래다. */
	@Test
	void staysOutOfRankingOneMatchShort() throws Exception {
		long artworkId = artworkWith(1_500_000L, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);

		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(RatingDisclosure.RANK_ELIGIBLE_FROM - 1))
				// **점수도 아직 안 준다.** 두 기준이 같은 수라 「측정 중」이면 순위도 없다
				.andExpect(jsonPath("$.data.rating").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.measuring").value(true))
				.andExpect(jsonPath("$.data.rankEligible").value(false));
	}

	/** 20회부터 랭킹 자격이 생긴다. 승률은 넷째 자리까지다(api.md 3.1 예시 0.6429). */
	@Test
	void becomesRankEligibleFromTwentyMatches() throws Exception {
		long artworkId = artworkWith(1_284_000L, 27, 15);

		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(42))
				.andExpect(jsonPath("$.data.rating").value(1284))
				.andExpect(jsonPath("$.data.wins").value(27))
				.andExpect(jsonPath("$.data.losses").value(15))
				.andExpect(jsonPath("$.data.winRate").value(0.6429))
				.andExpect(jsonPath("$.data.tier").value("GOLD"))
				.andExpect(jsonPath("$.data.measuring").value(false))
				.andExpect(jsonPath("$.data.rankEligible").value(true));
	}

	/** 티어 경계는 1000 / 1200 / 1400 / 1600이다(RTG-06). */
	@Test
	void mapsTierAtEachBoundary() throws Exception {
		long bronze = artworkWith(999_999L, 20, 0);
		long silver = artworkWith(1_000_000L, 20, 0);
		long platinum = artworkWith(1_400_000L, 20, 0);
		long diamond = artworkWith(1_600_000L, 20, 0);

		expectTier(bronze, "BRONZE");
		expectTier(silver, "SILVER");
		expectTier(platinum, "PLATINUM");
		expectTier(diamond, "DIAMOND");
	}

	/** 갤러리에서 내려간 작품도 Rating은 남는다. 숨긴 작품도 같다. */
	@Test
	void servesTheRatingOfWithdrawnAndHiddenWorks() throws Exception {
		// 철회는 공개된 작품이 내려가는 것이다(ACTIVE → WITHDRAWN). Rating 조회는 Evaluation 후보 읽기 모델을 보고,
		// 읽기 모델은 공개된 적 있는 작품의 이벤트로 채워진다(MSA 4단계, 결정 #22)
		long withdrawn = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "ACTIVE", false);
		jdbc.sql("UPDATE artworks SET status = 'WITHDRAWN' WHERE id = :id").param("id", withdrawn).update();
		long hidden = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "ACTIVE", true);
		EvaluationFixtures.insertRating(jdbc, withdrawn, 1_300_000L, 20, 0);
		EvaluationFixtures.insertRating(jdbc, hidden, 1_100_000L, 15, 5);

		mockMvc.perform(get("/api/works/{id}/rating", withdrawn))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.rating").value(1300));
		mockMvc.perform(get("/api/works/{id}/rating", hidden))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.rating").value(1100));
	}

	/** 업로드가 끝나지 않은 작품은 존재를 알리지 않는다. */
	@Test
	void hidesWorksThatHaveNotFinishedUploading() throws Exception {
		long pending = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "UPLOAD_PENDING", false);
		long expired = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "UPLOAD_EXPIRED", false);

		for (long artworkId : new long[] {pending, expired}) {
			mockMvc.perform(get("/api/works/{id}/rating", artworkId))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		}
	}

	@Test
	void reportsAnUnknownWorkAsNotFound() throws Exception {
		long missing = jdbc.sql("SELECT COALESCE(MAX(id), 0) + 1000 FROM artworks").query(Long.class).single();

		mockMvc.perform(get("/api/works/{id}/rating", missing))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	/** 경로 변수가 long으로 변환되지 않는 값은 400이어야 한다. 500으로 새면 안 된다. */
	@Test
	void rejectsAWorkIdThatIsNotALong() throws Exception {
		mockMvc.perform(get("/api/works/{id}/rating", "abc"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		mockMvc.perform(get("/api/works/{id}/rating", "9999999999999999999"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private void expectTier(long artworkId, String tier) throws Exception {
		mockMvc.perform(get("/api/works/{id}/rating", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.tier").value(tier));
	}

	private long artworkWith(long ratingMilli, long wins, long losses) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, artworkId, ratingMilli, wins, losses);
		return artworkId;
	}

	private static long counter() {
		return System.nanoTime() % 100_000;
	}
}
