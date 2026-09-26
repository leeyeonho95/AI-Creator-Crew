package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * `GET /api/rankings/creators`(api.md 3.3). 상위 3작 평균, 3작 미만 제외, 그리고 작품 랭킹과
 * <b>반대인</b> 조건 — 숨긴 작품과 내려간 작품도 점수에 넣는다(성적 세탁 방지) — 을 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class CreatorRankingApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long styleTagId;
	private final List<Long> creators = new ArrayList<>();

	@BeforeEach
	void seed() {
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-5");
		assertThat(eligibleCreatorCount()).isZero();
	}

	@AfterEach
	void cleanUp() {
		if (creators.isEmpty()) {
			return;
		}
		jdbc.sql("""
				DELETE FROM artwork_ratings WHERE artwork_id IN (
					SELECT id FROM artworks WHERE creator_id IN (:ids)
				)
				""").param("ids", creators).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:ids)").param("ids", creators).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", creators).update();
		creators.clear();
	}

	@Test
	void scoresTheAverageOfTheTopThreeWorks() throws Exception {
		// 상위 3작은 1800, 1500, 1200 → 평균 1500. 네 번째 900은 점수에 들어가지 않는다.
		long creator = creator("cr-top3");
		long topWork = eligible(creator, 1_800_000L);
		eligible(creator, 1_500_000L);
		eligible(creator, 1_200_000L);
		eligible(creator, 900_000L);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].rank").value(1))
				.andExpect(jsonPath("$.data.items[0].score").value(1500))
				// 티어 경계는 1000/1200/1400/1600이므로 1500은 PLATINUM이다(RTG-06).
				.andExpect(jsonPath("$.data.items[0].tier").value("PLATINUM"))
				.andExpect(jsonPath("$.data.items[0].countedWorks").value(3))
				.andExpect(jsonPath("$.data.items[0].topWorkId").value(String.valueOf(topWork)))
				.andExpect(jsonPath("$.data.items[0].topThumbUrl", startsWith("http")))
				// 창작자는 객체 형태다. handle 컬럼은 존재하지 않는다.
				.andExpect(jsonPath("$.data.items[0].creator.userId").value(String.valueOf(creator)))
				.andExpect(jsonPath("$.data.items[0].creator.nickname").value("cr-top3"))
				.andExpect(jsonPath("$.data.items[0].creator.isMentor").value(false))
				.andExpect(jsonPath("$.data.items[0].handle").doesNotExist())
				.andExpect(jsonPath("$.data.items[0].nickname").doesNotExist());
	}

	/** 자격 작품이 2개면 목록에 없다(RTG-05). */
	@Test
	void excludesCreatorsWithFewerThanThreeEligibleWorks() throws Exception {
		long two = creator("cr-two");
		eligible(two, 1_900_000L);
		eligible(two, 1_900_000L);
		long three = creator("cr-three");
		eligible(three, 1_100_000L);
		eligible(three, 1_100_000L);
		eligible(three, 1_100_000L);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].creator.userId").value(String.valueOf(three)));
	}

	/** 20회 미만 작품은 자격이 없다. 세 작품 중 하나가 19회면 목록에서 빠진다. */
	@Test
	void countsOnlyWorksWithTwentyMatchesOrMore() throws Exception {
		long creator = creator("cr-young");
		eligible(creator, 1_500_000L);
		eligible(creator, 1_500_000L);
		artworkWith(creator, 1_900_000L, "ACTIVE", false, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.total").value(0));
	}

	/**
	 * 숨긴 작품은 점수에 들어간다(README 3.5, 체인 3-3). 작품 랭킹(3.2)이 제외하는 것과 다른 점이다.
	 * 대표 작품만 공개 작품에서 고르므로 점수 1위 작품과 대표 작품이 다를 수 있다.
	 */
	@Test
	void keepsHiddenWorksInTheScoreButNotAsTheCover() throws Exception {
		long creator = creator("cr-hidden");
		long hiddenTop = artworkWith(creator, 1_800_000L, "ACTIVE", true, 20, 0);
		artworkWith(creator, 1_500_000L, "ACTIVE", true, 20, 0);
		long publicWork = eligible(creator, 1_200_000L);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				// 1800 + 1500 + 1200 의 평균 1500. 숨긴 작품이 빠졌다면 3작 미만으로 제외됐을 것이다.
				.andExpect(jsonPath("$.data.items[0].score").value(1500))
				.andExpect(jsonPath("$.data.items[0].countedWorks").value(3))
				// 대표 작품은 공개 작품 중 최고점이다. 숨긴 1800짜리가 아니다.
				.andExpect(jsonPath("$.data.items[0].topWorkId").value(String.valueOf(publicWork)))
				.andExpect(jsonPath("$.data.items[0].topThumbUrl", startsWith("http")));

		assertThat(hiddenTop).isPositive();
	}

	/**
	 * 내려간 작품은 점수에 넣지 않는다. 정본(README 3.5)이 숨긴 작품만 포함으로 정했고, 상위 3작 평균에서는
	 * 작품을 더 넣으면 점수가 오르기만 해서 "세탁 방지"라는 근거가 성립하지 않는다. 내린 작품의 성적이
	 * 공개 점수에 영구히 남는 것도 문제다.
	 */
	@Test
	void leavesWithdrawnWorksOutOfTheScore() throws Exception {
		long creator = creator("cr-withdrawn");
		eligible(creator, 1_000_000L);
		eligible(creator, 1_000_000L);
		artworkWith(creator, 1_900_000L, "WITHDRAWN", false, 20, 0);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				// 공개·숨김 작품이 2개뿐이므로 3작 미만으로 목록에서 빠진다.
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.total").value(0));
	}

	/** 자격 작품이 전부 숨김이면 대표 작품이 없다. 점수는 그대로 나온다. */
	@Test
	void leavesTheCoverEmptyWhenEveryWorkIsHidden() throws Exception {
		long creator = creator("cr-allhid");
		artworkWith(creator, 1_300_000L, "ACTIVE", true, 20, 0);
		artworkWith(creator, 1_300_000L, "ACTIVE", true, 20, 0);
		artworkWith(creator, 1_300_000L, "ACTIVE", true, 20, 0);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].score").value(1300))
				.andExpect(jsonPath("$.data.items[0].topWorkId").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].topThumbUrl").value(nullValue()));
	}

	/** 점수가 같으면 user_id 오름차순이다. cursor가 위치를 유일하게 정할 수 있어야 한다. */
	@Test
	void breaksTiesByCreatorIdAscending() throws Exception {
		long first = creator("cr-tie-a");
		long second = creator("cr-tie-b");
		for (long creator : List.of(first, second)) {
			eligible(creator, 1_400_000L);
			eligible(creator, 1_400_000L);
			eligible(creator, 1_400_000L);
		}

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].creator.userId").value(String.valueOf(Math.min(first, second))))
				.andExpect(jsonPath("$.data.items[1].creator.userId").value(String.valueOf(Math.max(first, second))));
	}

	@Test
	void continuesRankNumberingAcrossPages() throws Exception {
		List<Long> byRank = new ArrayList<>();
		for (int index = 0; index < 3; index++) {
			long creator = creator("cr-p" + index);
			long rating = 1_500_000L - index * 100_000L;
			eligible(creator, rating);
			eligible(creator, rating);
			eligible(creator, rating);
			byRank.add(creator);
		}

		MvcResult firstPage = mockMvc.perform(get("/api/rankings/creators")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(2)))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.hasNext").value(true))
				.andExpect(jsonPath("$.data.items[0].rank").value(1))
				.andExpect(jsonPath("$.data.items[1].rank").value(2))
				.andReturn();
		String cursor = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.data.nextCursor");
		// cursor는 score_milli:user_id를 base64url로 담는다.
		assertThat(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8))
				.isEqualTo("1400000:" + byRank.get(1));

		mockMvc.perform(get("/api/rankings/creators")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2")
					.param("cursor", cursor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].rank").value(3))
				.andExpect(jsonPath("$.data.items[0].creator.userId").value(String.valueOf(byRank.get(2))))
				.andExpect(jsonPath("$.data.hasNext").value(false));
	}

	/** 평균은 정수 나눗셈이다. 1000 + 1000 + 1001 → 3001 / 3 = 1000.333…이 1000으로 절단된다. */
	@Test
	void truncatesTheAverageTowardZero() throws Exception {
		long creator = creator("cr-trunc");
		eligible(creator, 1_000_000L);
		eligible(creator, 1_000_000L);
		eligible(creator, 1_001_000L);

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].score").value(1000));
	}

	/**
	 * 3으로 나뉘지 않는 동률 점수를 여럿 두고 끝까지 페이징한다. 받은 항목 수의 합이 `total`과 같아야 하고
	 * `rank`가 1..N 연속이어야 한다.
	 *
	 * <p>`SUM(rating_milli)`은 PostgreSQL에서 numeric이다. bigint로 캐스트하지 않으면 cursor에 실린
	 * 절단 정수와 DB 안의 소수가 어긋나 같은 점수대의 창작자가 영구히 누락되고 `rank`가 부풀려진다.
	 * 동률만 있거나 비정수 점수만 있는 테스트로는 잡히지 않는다 — 둘이 만나야 드러난다.
	 */
	@Test
	void pagesThroughTiedCreatorsWhoseAverageIsNotAWholeNumber() throws Exception {
		int creatorCount = 4;
		for (int index = 0; index < creatorCount; index++) {
			long creator = creator("cr-frac" + index);
			// 합 3001000은 3으로 나뉘지 않는다 → score_milli 1000333, 네 창작자가 모두 동률이다.
			eligible(creator, 1_000_000L);
			eligible(creator, 1_000_000L);
			eligible(creator, 1_001_000L);
		}

		List<String> seen = new ArrayList<>();
		List<Integer> ranks = new ArrayList<>();
		String cursor = null;
		for (int page = 0; page < creatorCount + 1; page++) {
			var request = get("/api/rankings/creators")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2");
			if (cursor != null) {
				request = request.param("cursor", cursor);
			}
			MvcResult result = mockMvc.perform(request)
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.total").value(creatorCount))
					.andReturn();
			String body = result.getResponse().getContentAsString();
			List<String> ids = JsonPath.read(body, "$.data.items[*].creator.userId");
			ranks.addAll(JsonPath.read(body, "$.data.items[*].rank"));
			seen.addAll(ids);
			boolean hasNext = JsonPath.read(body, "$.data.hasNext");
			if (!hasNext) {
				break;
			}
			cursor = JsonPath.read(body, "$.data.nextCursor");
		}

		// 누락도 중복도 없어야 한다.
		assertThat(seen).hasSize(creatorCount).doesNotHaveDuplicates();
		assertThat(ranks).containsExactly(1, 2, 3, 4);
	}

	@Test
	void rejectsAStyleThatDoesNotExist() throws Exception {
		long missing = jdbc.sql("SELECT MAX(id) + 1000 FROM tags").query(Long.class).single();

		mockMvc.perform(get("/api/rankings/creators").param("style", String.valueOf(missing)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("STYLE_NOT_FOUND"));
	}

	@Test
	void rejectsALimitOutsideTheAllowedRange() throws Exception {
		for (String limit : List.of("0", "51")) {
			mockMvc.perform(get("/api/rankings/creators")
						.param("style", String.valueOf(styleTagId))
						.param("limit", limit))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		}
	}

	private long creator(String nickname) {
		long id = EvaluationFixtures.insertUser(jdbc, nickname);
		creators.add(id);
		return id;
	}

	private long eligible(long creatorId, long ratingMilli) {
		return artworkWith(creatorId, ratingMilli, "ACTIVE", false, 20, 0);
	}

	private long artworkWith(long creatorId, long ratingMilli, String status, boolean hidden,
			long wins, long losses) {
		long artworkId = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, status, hidden);
		EvaluationFixtures.insertRating(jdbc, artworkId, ratingMilli, wins, losses);
		return artworkId;
	}

	private long eligibleCreatorCount() {
		return jdbc.sql("""
				SELECT COUNT(*) FROM (
					SELECT a.creator_id
					FROM artwork_ratings r
					JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE'
					JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true AND t.tag_id = :style
					WHERE r.comparison_count >= 20
					GROUP BY a.creator_id
					HAVING COUNT(*) >= 3
				) eligible
				""").param("style", styleTagId).query(Long.class).single();
	}
}
