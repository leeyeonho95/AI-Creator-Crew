package com.ssafy.aicc.evaluation.adapter;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.evaluation.application.CreatorRankingSource;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * {@link CreatorRankingSource}의 실제 구현.
 *
 * <p>자격 작품은 `status = 'ACTIVE'`이며 `hidden`을 보지 않는다. 작품 랭킹(3.2)이 공개 작품만 세는 것과
 * 다른 점이며, 정본은 README 3.5의 "숨긴 작품: 랭킹 표시에서 제외, 창작자 점수 계산에는 포함"(체인 3-3)이다.
 *
 * <p>처음에는 `WITHDRAWN`도 같은 이유로 넣었는데 검수에서 근거가 반대임을 지적받아 되돌렸다. 점수가
 * <b>상위 3작 평균</b>이라 작품을 더 넣으면 점수는 오르기만 한다 — 숨기거나 내려서 점수를 올릴 수는
 * 없으므로 "세탁 방지"는 이 지표에 성립하지 않는다. 내린 작품을 넣으면 오히려 그 성적이 공개 점수에
 * 영구히 남아 뺄 방법이 없다. 정본에 없는 확장이라 문구대로 `ACTIVE`만 둔다.
 *
 * <p>대표 작품(`top_public_artwork_id`)만 공개 작품에서 고른다 — 숨긴 작품의 썸네일을 내보내면 안 된다.
 *
 * <p>점수는 1/1000 단위 평균이며 `bigint / bigint`로 나눠 0 방향 절단한다. 두 CAST가 꼭 필요하다 —
 * PostgreSQL의 `sum(bigint)`는 bigint가 아니라 <b>numeric</b>을 반환하므로, 캐스트 없이 나누면 소수가 남는다.
 * 그러면 Java가 절단한 정수로 만든 cursor와 DB 안의 소수 값이 어긋나 같은 점수대의 창작자가 페이지에서
 * 영구히 누락되고 `rank`도 부풀려진다(검수에서 발견).
 *
 * <p>`(SUM(...) / :topWorks)::bigint`로는 고칠 수 없다. numeric을 bigint로 캐스트하면 절단이 아니라
 * <b>반올림</b>이다.
 */
@Component
class JdbcCreatorRankingSource implements CreatorRankingSource {

	private static final int TOP_WORKS = 3;

	/**
	 * 창작자별 자격 작품에 순번을 매기고 상위 3작만 남겨 평균을 낸다. 3작 미만은 HAVING에서 걸러진다.
	 * 집계 쿼리와 목록 쿼리가 같은 정의를 써야 `rank`가 실제 위치와 맞으므로 이 CTE를 공유한다.
	 */
	private static final String SCORED = """
			WITH eligible AS (
			    SELECT a.creator_id,
			           r.artwork_id,
			           r.rating_milli,
			           (a.status = 'ACTIVE' AND a.hidden = false) AS displayable,
			           ROW_NUMBER() OVER (
			               PARTITION BY a.creator_id
			               ORDER BY r.rating_milli DESC, r.artwork_id ASC
			           ) AS rating_rank
			    FROM artwork_ratings r
			    JOIN artworks a
			      ON a.id = r.artwork_id
			     AND a.status = 'ACTIVE'
			    JOIN artwork_tags primary_style
			      ON primary_style.artwork_id = a.id
			     AND primary_style.primary_style = true
			     AND primary_style.tag_id = :styleTagId
			    WHERE r.comparison_count >= :minMatches
			),
			scored AS (
			    SELECT creator_id,
			           CAST(SUM(rating_milli) AS bigint) / CAST(:topWorks AS bigint) AS score_milli,
			           COUNT(*) AS counted_works
			    FROM eligible
			    WHERE rating_rank <= :topWorks
			    GROUP BY creator_id
			    HAVING COUNT(*) = :topWorks
			),
			ranked AS (
			    SELECT s.*,
			           ROW_NUMBER() OVER (ORDER BY s.score_milli DESC, s.creator_id ASC) AS rank,
			           COUNT(*) OVER () AS total
			    FROM scored s
			),
			top_public AS (
			    SELECT creator_id, artwork_id
			    FROM (
			        SELECT creator_id,
			               artwork_id,
			               ROW_NUMBER() OVER (
			                   PARTITION BY creator_id
			                   ORDER BY rating_milli DESC, artwork_id ASC
			               ) AS display_rank
			        FROM eligible
			        WHERE displayable
			    ) covers
			    WHERE display_rank = 1
			)
			""";

	/**
	 * 목록·`rank`·`total`을 한 번에 얻는다. cursor 위치까지 다시 세지 않아도 `rank`가 전역 순위다.
	 * 예전에는 집계 쿼리와 목록 쿼리가 CTE를 각각 실행해 요청당 비용이 두 배였다(7-4 검수 M-2).
	 */
	private static final String PAGE_SQL = SCORED + """
			SELECT r.creator_id,
			       u.nickname,
			       u.is_mentor,
			       u.profile_image,
			       r.score_milli,
			       r.counted_works,
			       t.artwork_id AS top_public_artwork_id,
			       r.rank,
			       r.total
			FROM ranked r
			JOIN user_profiles u ON u.user_id = r.creator_id
			LEFT JOIN top_public t ON t.creator_id = r.creator_id
			WHERE (
			        CAST(:cursorScore AS bigint) IS NULL
			     OR r.score_milli < CAST(:cursorScore AS bigint)
			     OR (r.score_milli = CAST(:cursorScore AS bigint)
			         AND r.creator_id > CAST(:cursorCreatorId AS bigint))
			)
			ORDER BY r.score_milli DESC, r.creator_id ASC
			LIMIT :limit
			""";

	/** 빈 페이지 전용 보조 집계. 위조된 cursor로 범위를 벗어나도 `total`이 0으로 보이지 않게 한다. */
	private static final String TOTAL_SQL = SCORED + """
			SELECT COUNT(*) AS total FROM scored
			""";

	private final JdbcClient jdbcClient;
	/** 프로필 사진도 비공개 버킷이라 주소에 서명이 붙는다. 작품 썸네일과 같은 해결기를 쓴다 */
	private final ArtworkImageUrlResolver imageUrlResolver;

	JdbcCreatorRankingSource(JdbcClient jdbcClient, ArtworkImageUrlResolver imageUrlResolver) {
		this.jdbcClient = jdbcClient;
		this.imageUrlResolver = imageUrlResolver;
	}

	/** 안 올린 사람은 null 이다. 화면이 닉네임 첫 글자로 떨어진다 */
	private String profileImage(String key) {
		return key == null || key.isBlank() ? null : imageUrlResolver.resolve(key);
	}

	@Override
	public CreatorPage findPage(long styleTagId, Position after, int limit) {
		// total은 모든 행에 같은 값으로 실려 온다(COUNT(*) OVER ()). 한 번만 읽는다.
		List<Row> rows = common(PAGE_SQL, styleTagId, after)
				.param("limit", limit)
				.query((rs, rowNum) -> new Row(
						new RankedCreator(
								rs.getLong("rank"),
								rs.getLong("creator_id"),
								rs.getString("nickname"),
								rs.getBoolean("is_mentor"),
								profileImage(rs.getString("profile_image")),
								rs.getLong("score_milli"),
								rs.getInt("counted_works"),
								rs.getObject("top_public_artwork_id") == null
										? null : rs.getLong("top_public_artwork_id")),
						rs.getLong("total")))
				.list();
		if (rows.isEmpty()) {
			// 행이 없으면 total을 실어 올 자리가 없다. 스타일이 비었을 수도, cursor가 범위를 벗어났을 수도 있다.
			return new CreatorPage(List.of(), countTotal(styleTagId));
		}
		List<RankedCreator> creators = new ArrayList<>(rows.size());
		for (Row row : rows) {
			creators.add(row.creator());
		}
		return new CreatorPage(creators, rows.get(0).total());
	}

	private long countTotal(long styleTagId) {
		return common(TOTAL_SQL, styleTagId, null).query(Long.class).single();
	}

	private record Row(RankedCreator creator, long total) {
	}

	private JdbcClient.StatementSpec common(String sql, long styleTagId, Position after) {
		return jdbcClient.sql(sql)
				.param("styleTagId", styleTagId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("topWorks", TOP_WORKS)
				.param("cursorScore", after == null ? null : after.sortValue())
				.param("cursorCreatorId", after == null ? null : after.tieBreaker());
	}
}
