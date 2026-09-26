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

import com.ssafy.aicc.artwork.service.MyArtworkService;
import com.ssafy.aicc.artwork.web.dto.MyArtworkListResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkResponse;
import com.ssafy.aicc.evaluation.readmodel.ArtworkRatingQueries;

/**
 * 작품 화면에 붙는 Evaluation 값(Rating 요약·Rating 순 페이지·내 출품작)을 읽기 모델로 계산해도 규칙이 그대로인가
 * (MSA 4단계). 3b 까지는 artwork 표를 JOIN 하던 쿼리였다. 기대값은 공개 규칙(RTG-02·04)에서 직접 적는다.
 *
 * <p>내 출품작은 Artwork 가 자기 표로 목록을 만들고 Evaluation 에 번호별 숫자만 묻는다(4단계 🔴 수정) — 숨김·제목을
 * 바꾼 직후 목록이 곧바로 따라와야 한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ArtworkRatingQueriesTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ArtworkRatingQueries queries;

	@Autowired
	private MyArtworkService myArtworks;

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

	/** 내 출품작: 필터별 집합과 최신순, 숫자는 번호별로 붙는다 */
	@Test
	void listsSubmittedWorksPerFilter() {
		assertThat(ids("all", null)).containsExactly(otherStyle, hiddenRanked, measuring, rankedLower, ranked);
		assertThat(ids("ranked", null)).containsExactly(otherStyle, rankedLower, ranked);
		assertThat(ids("measuring", null)).containsExactly(measuring);
		assertThat(ids("hidden", null)).containsExactly(hiddenRanked);
		assertThat(ids("all", otherStyleId)).containsExactly(otherStyle);

		MyArtworkResponse first = list("all", null, 1, 10).items().stream()
				.filter(item -> item.workId().equals(Long.toString(ranked))).findFirst().orElseThrow();
		assertThat(first.rating()).isEqualTo(1600);
		assertThat(first.matchCount()).isEqualTo(25);
		assertThat(first.styleRank()).isEqualTo(aboveInStyle(1_600_000) + 1);
		MyArtworkResponse unrated = list("all", null, 1, 10).items().stream()
				.filter(item -> item.workId().equals(Long.toString(measuring))).findFirst().orElseThrow();
		assertThat(unrated.rating()).isNull();
		assertThat(unrated.styleRank()).isNull();
		assertThat(list("all", null, 2, 2).total()).isEqualTo(5);
		assertThat(list("all", null, 2, 2).items()).extracting(MyArtworkResponse::workId)
				.containsExactly(Long.toString(measuring), Long.toString(rankedLower));
	}

	/**
	 * 숨김·제목을 바꾸면 목록이 곧바로 따라온다. Evaluation 읽기 모델(relay 로 비동기 반영)을 거치지 않는다 — 읽기 모델을
	 * 옛 값으로 남겨 두고 확인한다.
	 */
	@Test
	void reflectsHidingAndRenamingImmediately() {
		jdbc.sql("ALTER TABLE artworks DISABLE TRIGGER USER").update();
		try {
			jdbc.sql("UPDATE artworks SET hidden = true, hidden_at = now(), title = '바뀐 제목' WHERE id = :id").param("id", ranked).update();
		} finally {
			jdbc.sql("ALTER TABLE artworks ENABLE TRIGGER USER").update();
		}
		assertThat(jdbc.sql("SELECT hidden FROM evaluation.candidate_artworks WHERE artwork_id = :id")
				.param("id", ranked).query(Boolean.class).single()).isFalse();

		assertThat(ids("hidden", null)).containsExactly(hiddenRanked, ranked);
		assertThat(ids("ranked", null)).containsExactly(otherStyle, rankedLower);
		MyArtworkResponse renamed = list("all", null, 1, 10).items().stream()
				.filter(item -> item.workId().equals(Long.toString(ranked))).findFirst().orElseThrow();
		assertThat(renamed.isHidden()).isTrue();
		assertThat(renamed.title()).isEqualTo("바뀐 제목");
	}

	private MyArtworkListResponse list(String filter, Long style, int page, int size) {
		return myArtworks.getWorks(creatorId, "submitted", page, size, filter, style);
	}

	private List<Long> ids(String filter, Long style) {
		return list(filter, style, 1, 50).items().stream().map(item -> Long.parseLong(item.workId())).toList();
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
