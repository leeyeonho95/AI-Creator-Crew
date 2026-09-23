package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries.SubmittedFilter;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries.SubmittedRow;

/**
 * 작품 화면에 붙는 Evaluation 값(Rating 요약·Rating 순 페이지·내 출품작)을 읽기 모델로 계산해도 규칙이 그대로인가
 * (MSA 4단계). 3b 까지는 artwork 표를 JOIN 하던 쿼리였다. 기대값은 공개 규칙(RTG-02·04)에서 직접 적는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ArtworkRatingQueriesTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ArtworkRatingQueries queries;

	private long creatorId;
	private long styleId;
	private long otherStyleId;
	private final List<Long> artworks = new ArrayList<>();
	private long ranked;
	private long rankedLower;
	private long measuring;
	private long hiddenRanked;
	private long otherStyle;
	private long hashtagId;

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 6);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id").param("n", "rq" + suffix)
				.query(Long.class).single();
		List<Long> styles = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 2")
				.query(Long.class).list();
		styleId = styles.get(0);
		otherStyleId = styles.get(1);
		hashtagId = jdbc.sql("INSERT INTO tags (category, code, display_name) VALUES ('HASHTAG', :c, :c) RETURNING id")
				.param("c", "rq-tag-" + suffix).query(Long.class).single();
		ranked = artwork(styleId, false, 25, 1_600_000);
		rankedLower = artwork(styleId, false, 21, 1_400_000);
		measuring = artwork(styleId, false, 3, 1_050_000);
		hiddenRanked = artwork(styleId, true, 30, 1_900_000);
		otherStyle = artwork(otherStyleId, false, 22, 1_300_000);
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, false, 'USER')")
				.param("a", rankedLower).param("t", hashtagId).update();
	}

	@AfterEach
	void cleanUp() {
		for (long id : artworks) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(id)).update();
			jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM evaluation.candidate_artworks WHERE artwork_id = :id").param("id", id).update();
		}
		jdbc.sql("DELETE FROM tags WHERE id = :id").param("id", hashtagId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	/** 순위는 같은 대표 화풍의 공개 작품끼리, 20경기 이상만. 숨긴 작품은 남의 순위를 밀어내지 않는다 */
	@Test
	void ranksWithinTheStyleAmongPublicEligibleWorks() {
		int above = aboveInStyle(1_600_000);
		assertThat(queries.summary(ranked)).get().satisfies(summary -> {
			assertThat(summary.rating()).isEqualTo(1600);
			assertThat(summary.matchCount()).isEqualTo(25);
			assertThat(summary.styleRank()).isEqualTo(above + 1);
		});
		assertThat(queries.summary(rankedLower).orElseThrow().styleRank()).isEqualTo(aboveInStyle(1_400_000) + 1);
		// 10경기 미만은 점수도 순위도 없다
		assertThat(queries.summary(measuring).orElseThrow().rating()).isNull();
		assertThat(queries.summary(measuring).orElseThrow().styleRank()).isNull();
		assertThat(queries.hasAnyMatch(measuring)).isTrue();
	}

	/** Rating 순 목록은 공개·20경기 이상만. 해시태그는 고른 것을 모두 가진 작품만(code 기준) */
	@Test
	void pagesRankEligibleWorksByRatingWithStyleAndHashtagFilters() {
		List<Long> inStyle = queries.rankEligible(styleId, List.of(), null, 100).artworkIds();
		assertThat(inStyle).contains(ranked, rankedLower).doesNotContain(measuring, hiddenRanked, otherStyle);
		assertThat(inStyle.indexOf(ranked)).isLessThan(inStyle.indexOf(rankedLower));

		String code = jdbc.sql("SELECT code FROM tags WHERE id = :id").param("id", hashtagId).query(String.class).single();
		assertThat(queries.rankEligible(null, List.of(code), null, 100).artworkIds()).containsExactly(rankedLower);
		assertThat(queries.rankEligible(null, List.of(code, code + "-없음"), null, 100).artworkIds()).isEmpty();
	}

	/** 내 출품작: 필터별 집합과 최신순 */
	@Test
	void listsSubmittedWorksPerFilter() {
		assertThat(ids(SubmittedFilter.ALL, null))
				.containsExactly(otherStyle, hiddenRanked, measuring, rankedLower, ranked);
		assertThat(ids(SubmittedFilter.RANKED, null)).containsExactly(otherStyle, rankedLower, ranked);
		assertThat(ids(SubmittedFilter.MEASURING, null)).containsExactly(measuring);
		assertThat(ids(SubmittedFilter.HIDDEN, null)).containsExactly(hiddenRanked);
		assertThat(ids(SubmittedFilter.ALL, otherStyleId)).containsExactly(otherStyle);

		SubmittedRow first = queries.submitted(creatorId, null, SubmittedFilter.ALL, 0, 10).rows().stream()
				.filter(row -> row.artworkId() == ranked).findFirst().orElseThrow();
		assertThat(first.rating()).isEqualTo(1600);
		assertThat(first.styleRank()).isEqualTo(aboveInStyle(1_600_000) + 1);
		assertThat(queries.submitted(creatorId, null, SubmittedFilter.ALL, 1, 2).total()).isEqualTo(5);
		assertThat(queries.submitted(creatorId, null, SubmittedFilter.ALL, 1, 2).rows()).hasSize(2);
	}

	private List<Long> ids(SubmittedFilter filter, Long style) {
		return queries.submitted(creatorId, style, filter, 0, 50).rows().stream().map(SubmittedRow::artworkId).toList();
	}

	/** 다른 테스트가 남긴 작품이 있어도 기대값이 맞게, 같은 화풍의 공개 20경기 이상 중 더 높은 작품을 센다 */
	private int aboveInStyle(long ratingMilli) {
		return jdbc.sql("""
				SELECT CAST(count(*) AS integer) FROM artwork_ratings r
				JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE' AND NOT a.hidden
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style AND t.tag_id = :style
				WHERE r.comparison_count >= 20 AND r.rating_milli > :rating
				""").param("style", styleId).param("rating", ratingMilli).query(Integer.class).single();
	}

	private long artwork(long style, boolean hidden, long matches, long ratingMilli) {
		long id = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, hidden_at, image_object_key, image_content_type,
				    image_size_bytes, image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at,
				    created_at)
				VALUES (:creatorId, 'rq', 'ACTIVE', 'UPLOADED', :hidden, CASE WHEN :hidden THEN now() END, :key,
				        'image/png', 1048576, 1024, 1024, :hash, now() + interval '15 minutes', now(),
				        now() + (:order * interval '1 second'))
				RETURNING id
				""")
				.param("creatorId", creatorId).param("hidden", hidden).param("order", artworks.size())
				.param("key", "works/rq/" + UUID.randomUUID() + ".png")
				.param("hash", (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", id).param("t", style).update();
		long wins = matches / 2;
		jdbc.sql("""
				INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count, algorithm_version)
				VALUES (:id, :rating, :wins, :losses, :matches, 'elo-test')
				""").param("id", id).param("rating", ratingMilli).param("wins", wins).param("losses", matches - wins)
				.param("matches", matches).update();
		artworks.add(id);
		return id;
	}
}
