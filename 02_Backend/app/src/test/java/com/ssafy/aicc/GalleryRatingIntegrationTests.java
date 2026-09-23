package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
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
import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * 커밋 7-5 — 갤러리에 Rating을 연동한 결과(artwork-integration.md 7절).
 *
 * <p>세 가지를 본다. 작품 상세의 `rating`·`matchCount`·`winRate`·`styleRank`가 채워지는지,
 * `sort=rating` 목록이 Rating 순서로 나오면서 측정 중 작품을 노출하지 않는지, 그리고 D19 판정에 쓸
 * `hasAnyMatch`가 동작하는지다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class GalleryRatingIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ArtworkRatingLookup ratingLookup;

	private long creatorId;
	private long styleTagId;
	private long otherStyleTagId;

	@BeforeEach
	void seed() {
		creatorId = EvaluationFixtures.insertUser(jdbc, "gr-" + counter());
		// 이 클래스 전용 스타일이다. 다른 테스트가 쓰지 않아야 랭킹·개수 단정이
		// 남의 작품에 흔들리지 않는다.
		//
		// 원래 style-8 이었는데 V10 이 그것을 active = false 로 내렸다(a3cf54b).
		// 비활성 스타일의 작품은 랭킹에는 실리지만 상세 조회가 404 라서
		// matchesTheRankShownByTheRankingApi 가 깨졌다.
		// style-9(픽셀 아트)는 아직 아무 테스트도 쓰지 않는 활성 스타일이다.
		//
		// V10 이 pixel-art 라는 code 로 넣었는데 V12 가 style-9 로 정정했다 —
		// FastAPI vocabulary 의 정식 code 가 그쪽이다. 여기를 pixel-art 로 두면
		// styleTagId() 가 빈 결과를 single() 로 꺼내려다 터진다.
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-9");
		otherStyleTagId = EvaluationFixtures.styleTagId(jdbc, "style-2");
		assertThat(eligibleCount()).isZero();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("""
				DELETE FROM artwork_ratings WHERE artwork_id IN (
					SELECT id FROM artworks WHERE creator_id = :id
				)
				""").param("id", creatorId).update();
		jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN (SELECT id FROM artworks WHERE creator_id = :id)")
				.param("id", creatorId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", creatorId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	/** 경기 20회 이상이면 상세에 점수·승률·순위가 모두 채워진다. 그 전에는 null·0이었다. */
	@Test
	void fillsRatingFieldsOnWorkDetail() throws Exception {
		long rival = artworkWith(1_900_000L, 40, 0);
		long artworkId = artworkWith(1_284_000L, 27, 15);

		mockMvc.perform(get("/api/works/{id}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.rating").value(1284))
				.andExpect(jsonPath("$.data.matchCount").value(42))
				.andExpect(jsonPath("$.data.winRate").value(0.6429))
				// 1900점 작품 다음이므로 같은 스타일에서 2위다.
				.andExpect(jsonPath("$.data.styleRank").value(2));

		assertThat(rival).isPositive();
	}

	/** 경기가 없는 작품은 행이 없다. 경기 0회로 보이고 점수는 공개하지 않는다. */
	@Test
	void reportsZeroMatchesForAWorkWithoutAnyRating() throws Exception {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);

		mockMvc.perform(get("/api/works/{id}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(0))
				.andExpect(jsonPath("$.data.rating").value(nullValue()))
				.andExpect(jsonPath("$.data.winRate").value(nullValue()))
				.andExpect(jsonPath("$.data.styleRank").value(nullValue()));
	}

	/** 10회 미만은 측정 중이라 점수·승률·순위가 전부 없다. 경기 수만 보인다(RTG-02). */
	@Test
	void hidesTheRatingWhileStillMeasuring() throws Exception {
		long artworkId = artworkWith(1_500_000L, 6, 3);

		mockMvc.perform(get("/api/works/{id}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(9))
				.andExpect(jsonPath("$.data.rating").value(nullValue()))
				.andExpect(jsonPath("$.data.winRate").value(nullValue()))
				.andExpect(jsonPath("$.data.styleRank").value(nullValue()));
	}

	/**
	 * <b>점수가 보이면 순위도 보인다.</b>
	 *
	 * <p>전에는 공개 기준이 10, 랭킹 기준이 20 이라 그 사이 열 판 동안 점수는 있는데
	 * 순위만 「-」였다. 사용자는 「1,165 인데 왜 순위가 없냐」고 물었고 화면 어디에도
	 * 답이 없었다. 2026-09-23 에 두 기준을 같은 수로 맞췄다 — 이 시험이 그 약속이다.
	 */
	@Test
	void showsTheRankAsSoonAsTheRatingIsVisible() throws Exception {
		long artworkId = artworkWith(1_350_000L, RatingDisclosure.VISIBLE_FROM, 0);

		mockMvc.perform(get("/api/works/{id}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(RatingDisclosure.VISIBLE_FROM))
				.andExpect(jsonPath("$.data.rating").value(1350))
				.andExpect(jsonPath("$.data.styleRank").value(notNullValue()));
	}

	/** `styleRank`는 대표 스타일 안에서만 센다. 다른 스타일의 고득점 작품은 순위를 밀지 않는다. */
	@Test
	void ranksWithinThePrimaryStyleOnly() throws Exception {
		long mine = artworkWith(1_200_000L, 20, 0);
		long otherStyleWork = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, otherStyleTagId);
		EvaluationFixtures.insertRating(jdbc, otherStyleWork, 1_900_000L, 40, 0);

		mockMvc.perform(get("/api/works/{id}", mine))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.styleRank").value(1));
	}

	/**
	 * 숨긴 작품과 내려간 작품은 남의 `styleRank`를 밀어내지 않는다. 밀어내면 상세의 순위가 랭킹 화면과
	 * 어긋나고, "보이지 않는 작품이 위에 있다"는 사실이 순위 숫자로 새어 나간다.
	 */
	@Test
	void keepsHiddenAndWithdrawnWorksOutOfStyleRank() throws Exception {
		long hidden = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "ACTIVE", true);
		EvaluationFixtures.insertRating(jdbc, hidden, 1_950_000L, 30, 0);
		long withdrawn = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "WITHDRAWN", false);
		EvaluationFixtures.insertRating(jdbc, withdrawn, 1_900_000L, 30, 0);
		long mine = artworkWith(1_100_000L, 20, 0);

		mockMvc.perform(get("/api/works/{id}", mine))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.styleRank").value(1));
	}

	/** 측정 중 작품도 남의 `styleRank`를 밀어내지 않는다. 랭킹에 없는 작품이기 때문이다(RTG-04). */
	@Test
	void keepsMeasuringWorksOutOfStyleRank() throws Exception {
		artworkWith(2_500_000L, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);
		long mine = artworkWith(1_100_000L, 20, 0);

		mockMvc.perform(get("/api/works/{id}", mine))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.styleRank").value(1));
	}

	/**
	 * `sort=rating`의 `total`도 공개 자격 작품만 센다. 목록은 작품 조회가 한 번 더 걸러 주지만
	 * `total`이 틀리면 숨긴 작품 수가 새어 나간다.
	 */
	@Test
	void countsOnlyPublicEligibleWorksInTheRatingOrderTotal() throws Exception {
		long visible = artworkWith(1_100_000L, 20, 0);
		long hidden = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "ACTIVE", true);
		EvaluationFixtures.insertRating(jdbc, hidden, 1_950_000L, 30, 0);
		long withdrawn = EvaluationFixtures.insertArtwork(jdbc, creatorId, styleTagId, "WITHDRAWN", false);
		EvaluationFixtures.insertRating(jdbc, withdrawn, 1_900_000L, 30, 0);

		mockMvc.perform(get("/api/works")
					.param("sort", "rating")
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(visible)));
	}

	/** 상세의 `styleRank`와 랭킹 목록의 `rank`가 같은 숫자여야 한다. 두 화면이 갈리면 신뢰가 깨진다. */
	@Test
	void matchesTheRankShownByTheRankingApi() throws Exception {
		List<Long> works = new ArrayList<>();
		works.add(artworkWith(1_900_000L, 20, 0));
		works.add(artworkWith(1_500_000L, 20, 0));
		works.add(artworkWith(1_500_000L, 20, 0));
		works.add(artworkWith(1_100_000L, 20, 0));

		MvcResult ranking = mockMvc.perform(get("/api/rankings/works")
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andReturn();
		String body = ranking.getResponse().getContentAsString();
		List<String> rankedIds = JsonPath.read(body, "$.data.items[*].workId");
		List<Integer> ranks = JsonPath.read(body, "$.data.items[*].rank");

		for (int index = 0; index < rankedIds.size(); index++) {
			mockMvc.perform(get("/api/works/{id}", rankedIds.get(index)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.styleRank").value(ranks.get(index)));
		}
		assertThat(rankedIds).hasSize(works.size());
	}

	@Test
	void ordersTheGalleryByRatingWhenAsked() throws Exception {
		long third = artworkWith(1_100_000L, 20, 0);
		long first = artworkWith(1_900_000L, 20, 0);
		long second = artworkWith(1_500_000L, 20, 0);

		mockMvc.perform(get("/api/works")
					.param("sort", "rating")
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(3)))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(first)))
				.andExpect(jsonPath("$.data.items[1].workId").value(String.valueOf(second)))
				.andExpect(jsonPath("$.data.items[2].workId").value(String.valueOf(third)))
				// 목록 DTO는 그대로다. Rating을 싣지 않는다.
				.andExpect(jsonPath("$.data.items[0].rating").doesNotExist())
				.andExpect(jsonPath("$.data.items[0].thumbUrl").isString());
	}

	/**
	 * 측정 중 작품은 `sort=rating` 목록에 없다. 점수를 내려보내지 않아도 순서만으로 상대적 Rating이
	 * 드러나면 RTG-02를 우회하기 때문이다.
	 */
	@Test
	void keepsMeasuringWorksOutOfTheRatingOrder() throws Exception {
		long eligible = artworkWith(1_100_000L, 20, 0);
		long measuring = artworkWith(1_900_000L, RatingDisclosure.RANK_ELIGIBLE_FROM - 1, 0);

		mockMvc.perform(get("/api/works")
					.param("sort", "rating")
					.param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(eligible)));

		// 최신순 목록에는 그대로 나온다. 순서가 Rating과 무관하기 때문이다.
		mockMvc.perform(get("/api/works").param("style", String.valueOf(styleTagId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(2)));

		assertThat(measuring).isPositive();
	}

	@Test
	void pagesTheRatingOrderWithACursor() throws Exception {
		List<Long> byRating = new ArrayList<>();
		for (int index = 0; index < 3; index++) {
			byRating.add(artworkWith(1_500_000L - index * 100_000L, 20, 0));
		}

		MvcResult firstPage = mockMvc.perform(get("/api/works")
					.param("sort", "rating")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(2)))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.hasNext").value(true))
				.andReturn();
		String cursor = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.data.nextCursor");

		mockMvc.perform(get("/api/works")
					.param("sort", "rating")
					.param("style", String.valueOf(styleTagId))
					.param("limit", "2")
					.param("cursor", cursor))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(byRating.get(2))))
				.andExpect(jsonPath("$.data.hasNext").value(false));
	}

	/** 해시태그 필터가 Rating 정렬에도 걸린다. 최신순과 같은 규칙이다. */
	@Test
	void appliesHashtagFilterToTheRatingOrder() throws Exception {
		long tagged = artworkWith(1_100_000L, 20, 0);
		long untagged = artworkWith(1_900_000L, 20, 0);
		long hashtagId = insertHashtag("야경-" + counter());
		jdbc.sql("""
				INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
				VALUES (:artworkId, :tagId, false, 'USER')
				""").param("artworkId", tagged).param("tagId", hashtagId).update();
		String code = jdbc.sql("SELECT code FROM tags WHERE id = :id").param("id", hashtagId)
				.query(String.class).single();

		mockMvc.perform(get("/api/works")
					.param("sort", "rating")
					.param("style", String.valueOf(styleTagId))
					.param("tags", code))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(tagged)));

		assertThat(untagged).isPositive();
	}

	/** 스타일을 지정하지 않으면 전체 스타일을 Rating 순으로 섞어 보여준다. */
	@Test
	void ordersAcrossEveryStyleWhenNoStyleIsGiven() throws Exception {
		long mine = artworkWith(1_100_000L, 20, 0);
		long other = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, otherStyleTagId);
		EvaluationFixtures.insertRating(jdbc, other, 1_900_000L, 40, 0);

		// 다른 테스트 클래스가 남긴 자격 작품이 섞일 수 있으므로 cursor로 끝까지 순회해 두 작품을 찾는다.
		List<String> ids = new ArrayList<>();
		String cursor = null;
		long total = -1;
		for (int page = 0; page < 200; page++) {
			var request = get("/api/works").param("sort", "rating").param("limit", "100");
			if (cursor != null) {
				request = request.param("cursor", cursor);
			}
			MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
			String body = result.getResponse().getContentAsString();
			ids.addAll(JsonPath.read(body, "$.data.items[*].workId"));
			total = ((Number) JsonPath.read(body, "$.data.total")).longValue();
			if (!(boolean) JsonPath.read(body, "$.data.hasNext")) {
				break;
			}
			cursor = JsonPath.read(body, "$.data.nextCursor");
		}

		assertThat(ids).hasSize((int) total).doesNotHaveDuplicates();
		assertThat(ids).contains(String.valueOf(other), String.valueOf(mine));
		assertThat(ids.indexOf(String.valueOf(other))).isLessThan(ids.indexOf(String.valueOf(mine)));
	}

	/** D19 판정에 쓸 신호. 대표 스타일 변경 API가 생기면 이 값으로 거부한다. */
	@Test
	void reportsWhetherAWorkHasPlayedAnyMatch() {
		long neverPlayed = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		long rowWithZero = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, rowWithZero, 1_000_000L, 0, 0);
		long played = artworkWith(1_000_000L, 1, 0);

		assertThat(ratingLookup.hasAnyMatch(neverPlayed)).isFalse();
		// 행이 있어도 경기 0회면 아직 아니다. 첫 투표 트랜잭션이 행을 먼저 만들 수 있다.
		assertThat(ratingLookup.hasAnyMatch(rowWithZero)).isFalse();
		assertThat(ratingLookup.hasAnyMatch(played)).isTrue();
	}

	private long artworkWith(long ratingMilli, long wins, long losses) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, artworkId, ratingMilli, wins, losses);
		return artworkId;
	}

	private long insertHashtag(String displayName) {
		return jdbc.sql("""
				INSERT INTO tags (category, code, display_name)
				VALUES ('HASHTAG', :code, :displayName)
				RETURNING id
				""")
				.param("code", "gr-tag-" + counter())
				.param("displayName", displayName)
				.query(Long.class)
				.single();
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
		return System.nanoTime() % 1_000_000;
	}
}
