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
 * `GET /api/rankings/works`(api.md 3.2). 자격 필터(20회 이상, 공개 상태), 정렬, cursor 페이지,
 * 그리고 `rank`가 페이지를 넘겨도 정렬 위치와 맞는지를 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WorkRankingApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long creatorId;
	private long styleTagId;
	private long otherStyleTagId;

	@BeforeEach
	void seed() {
		creatorId = EvaluationFixtures.insertUser(jdbc, "kc-" + counter());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-3");
		otherStyleTagId = EvaluationFixtures.styleTagId(jdbc, "style-4");
		// 다른 테스트가 남긴 style-3 자격 작품이 순위를 흔들지 않게 먼저 확인한다.
		assertThat(eligibleCount()).isZero();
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

	@Test
	void ordersByRatingAndExposesTheFullRow() throws Exception {
		long second = eligible(1_500_000L, 30, 10);
		long first = eligible(1_842_375L, 310, 125);

		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(2)))
				.andExpect(jsonPath("$.data.total").value(2))
				.andExpect(jsonPath("$.data.hasNext").value(false))
				.andExpect(jsonPath("$.data.nextCursor").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].rank").value(1))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(first)))
				.andExpect(jsonPath("$.data.items[0].rating").value(1842))
				.andExpect(jsonPath("$.data.items[0].matchCount").value(435))
				.andExpect(jsonPath("$.data.items[0].winRate").value(0.7126))
				.andExpect(jsonPath("$.data.items[0].tier").value("DIAMOND"))
				.andExpect(jsonPath("$.data.items[0].thumbUrl", startsWith("http")))
				.andExpect(jsonPath("$.data.items[0].width").value(1024))
				// 창작자는 객체 형태다. handle 컬럼은 없다.
				.andExpect(jsonPath("$.data.items[0].creator.userId").value(String.valueOf(creatorId)))
				.andExpect(jsonPath("$.data.items[0].creator.nickname").isString())
				.andExpect(jsonPath("$.data.items[0].creator.isMentor").value(false))
				.andExpect(jsonPath("$.data.items[0].handle").doesNotExist())
				.andExpect(jsonPath("$.data.items[1].rank").value(2))
				.andExpect(jsonPath("$.data.items[1].workId").value(String.valueOf(second)))
				.andExpect(jsonPath("$.data.items[1].tier").value("PLATINUM"));
	}

	/** 점수가 같으면 artwork_id 오름차순이다. cursor가 위치를 유일하게 정할 수 있어야 한다. */
	@Test
	void breaksTiesByArtworkIdAscending() throws Exception {
		long lower = eligible(1_300_000L, 20, 0);
		long higher = eligible(1_300_000L, 20, 0);

		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(Math.min(lower, higher))))
				.andExpect(jsonPath("$.data.items[1].workId").value(String.valueOf(Math.max(lower, higher))));
	}

	/** 19회는 목록에 없다. `total`에도 세지 않는다(RTG-04). */
	@Test
	void excludesWorksBelowTwentyMatches() throws Exception {
		long ranked = eligible(1_100_000L, 20, 0);
		long measuring = artworkWith(1_900_000L, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);

		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(ranked)));

		assertThat(measuring).isPositive();
	}

	/** 숨긴 작품과 내려간 작품은 작품 랭킹에서 빠진다. 창작자 랭킹(3.3)과 조건이 다르다. */
	@Test
	void excludesHiddenAndWithdrawnWorks() throws Exception {
		long visible = eligible(1_200_000L, 20, 0);
		long hidden = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "ACTIVE", true);
		long withdrawn = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "WITHDRAWN", false);
		EvaluationFixtures.insertRating(jdbc, hidden, 1_900_000L, 40, 0);
		EvaluationFixtures.insertRating(jdbc, withdrawn, 1_950_000L, 40, 0);

		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(visible)));
	}

	/** 다른 스타일의 작품은 섞이지 않는다. */
	@Test
	void keepsStylesSeparate() throws Exception {
		long mine = eligible(1_200_000L, 20, 0);
		long other = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, otherStyleTagId);
		EvaluationFixtures.insertRating(jdbc, other, 1_900_000L, 40, 0);

		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(mine)));
	}

	/** cursor로 넘긴 두 번째 페이지의 `rank`가 이어져야 한다. 매번 집계로 구하는 이유다. */
	@Test
	void continuesRankNumberingAcrossPages() throws Exception {
		List<Long> byRank = new ArrayList<>();
		for (int index = 0; index < 5; index++) {
			byRank.add(eligible(1_500_000L - index * 10_000L, 20, 0));
		}

		MvcResult firstPage = mockMvc.perform(get("/api/rankings/works")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(2)))
				.andExpect(jsonPath("$.data.total").value(5))
				.andExpect(jsonPath("$.data.hasNext").value(true))
				.andExpect(jsonPath("$.data.items[0].rank").value(1))
				.andExpect(jsonPath("$.data.items[1].rank").value(2))
				.andReturn();
		String cursor = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.data.nextCursor");
		// cursor는 rating_milli:artwork_id를 base64url로 담는다(api.md 3.2).
		assertThat(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8))
				.isEqualTo("1490000:" + byRank.get(1));

		MvcResult secondPage = mockMvc.perform(get("/api/rankings/works")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2")
					.param("cursor", cursor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(2)))
				.andExpect(jsonPath("$.data.total").value(5))
				.andExpect(jsonPath("$.data.hasNext").value(true))
				.andExpect(jsonPath("$.data.items[0].rank").value(3))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(byRank.get(2))))
				.andExpect(jsonPath("$.data.items[1].rank").value(4))
				.andReturn();
		String lastCursor = JsonPath.read(secondPage.getResponse().getContentAsString(), "$.data.nextCursor");

		mockMvc.perform(get("/api/rankings/works")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2")
					.param("cursor", lastCursor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].rank").value(5))
				.andExpect(jsonPath("$.data.hasNext").value(false))
				.andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
	}

	/** 순위를 cursor에 싣지 않으므로, 페이지 사이에 앞 작품 점수가 바뀌면 다음 페이지 rank가 그에 맞게 따라간다. */
	@Test
	void recomputesRankWhenRatingsChangeBetweenPages() throws Exception {
		long top = eligible(1_500_000L, 20, 0);
		long middle = eligible(1_400_000L, 20, 0);
		long bottom = eligible(1_300_000L, 20, 0);

		MvcResult firstPage = mockMvc.perform(get("/api/rankings/works")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(top)))
				.andReturn();
		String cursor = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.data.nextCursor");

		// 첫 페이지 뒤에 새 작품이 최상위로 들어온다. middle의 실제 위치는 3위가 된다.
		eligible(1_900_000L, 20, 0);

		mockMvc.perform(get("/api/rankings/works")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "1")
					.param("cursor", cursor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(middle)))
				.andExpect(jsonPath("$.data.items[0].rank").value(3))
				.andExpect(jsonPath("$.data.total").value(4));

		assertThat(bottom).isPositive();
	}

	@Test
	void reportsAnEmptyStyleAsAnEmptyPage() throws Exception {
		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(0)))
				.andExpect(jsonPath("$.data.total").value(0))
				.andExpect(jsonPath("$.data.hasNext").value(false));
	}

	@Test
	void rejectsAStyleThatDoesNotExist() throws Exception {
		long missing = jdbc.sql("SELECT MAX(id) + 1000 FROM tags").query(Long.class).single();

		mockMvc.perform(get("/api/rankings/works").param("style", String.valueOf(missing)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("STYLE_NOT_FOUND"));
	}

	@Test
	void rejectsALimitOutsideTheAllowedRange() throws Exception {
		for (String limit : List.of("0", "51")) {
			mockMvc.perform(get("/api/rankings/works")
						.param("style", String.valueOf(styleTagId))
						.param("limit", limit))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		}
	}

	@Test
	void rejectsACursorThatIsNotEncodedCorrectly() throws Exception {
		for (String cursor : List.of("not-base64!!", encoded("1500000"), encoded("abc:1"))) {
			mockMvc.perform(get("/api/rankings/works")
						.param("style", String.valueOf(styleTagId))
						.param("cursor", cursor))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		}
	}

	@Test
	void requiresTheStyleParameter() throws Exception {
		mockMvc.perform(get("/api/rankings/works"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private static String encoded(String raw) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	private long eligible(long ratingMilli, long wins, long losses) {
		return artworkWith(ratingMilli, wins, losses);
	}

	private long artworkWith(long ratingMilli, long wins, long losses) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, artworkId, ratingMilli, wins, losses);
		return artworkId;
	}

	private long eligibleCount() {
		return jdbc.sql("""
				SELECT COUNT(*) FROM artwork_ratings r
				JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE' AND a.hidden = false
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true AND t.tag_id = :style
				WHERE r.comparison_count >= 20
				""").param("style", styleTagId).query(Long.class).single();
	}

	private static long counter() {
		return System.nanoTime() % 100_000;
	}
}
