package com.ssafy.aicc.evaluation.adapter;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.CreatorRankingSource;
import com.ssafy.aicc.evaluation.application.RankingCounts;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * {@link CreatorRankingSource}의 실제 구현.
 *
 * <p>자격 작품은 `status IN ('ACTIVE', 'WITHDRAWN')`이며 `hidden`을 보지 않는다. 작품 랭킹(3.2)이
 * 공개 작품만 세는 것과 반대다. 숨기거나 내려서 점수를 세탁하지 못하게 하려는 것이다(체인 3-3).
 * 대표 작품(`top_public_artwork_id`)만 공개 작품에서 고른다 — 숨긴 작품의 썸네일을 내보내면 안 된다.
 *
 * <p>점수는 1/1000 단위 평균을 정수 나눗셈으로 구한다. 부동소수를 쓰지 않아 cursor 위치가 흔들리지 않는다.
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
			     AND a.status IN ('ACTIVE', 'WITHDRAWN')
			    JOIN artwork_tags primary_style
			      ON primary_style.artwork_id = a.id
			     AND primary_style.primary_style = true
			     AND primary_style.tag_id = :styleTagId
			    WHERE r.comparison_count >= :minMatches
			),
			scored AS (
			    SELECT creator_id,
			           SUM(rating_milli) / :topWorks AS score_milli,
			           COUNT(*) AS counted_works
			    FROM eligible
			    WHERE rating_rank <= :topWorks
			    GROUP BY creator_id
			    HAVING COUNT(*) = :topWorks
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
			    ) ranked
			    WHERE display_rank = 1
			)
			""";

	private static final String PAGE_SQL = SCORED + """
			SELECT s.creator_id,
			       u.nickname,
			       u.is_mentor,
			       s.score_milli,
			       s.counted_works,
			       t.artwork_id AS top_public_artwork_id
			FROM scored s
			JOIN users u ON u.id = s.creator_id
			LEFT JOIN top_public t ON t.creator_id = s.creator_id
			WHERE (
			        CAST(:cursorScore AS bigint) IS NULL
			     OR s.score_milli < CAST(:cursorScore AS bigint)
			     OR (s.score_milli = CAST(:cursorScore AS bigint)
			         AND s.creator_id > CAST(:cursorCreatorId AS bigint))
			)
			ORDER BY s.score_milli DESC, s.creator_id ASC
			LIMIT :limit
			""";

	private static final String COUNT_SQL = SCORED + """
			SELECT COUNT(*) AS total,
			       COUNT(*) FILTER (
			           WHERE s.score_milli > CAST(:cursorScore AS bigint)
			              OR (s.score_milli = CAST(:cursorScore AS bigint)
			                  AND s.creator_id <= CAST(:cursorCreatorId AS bigint))
			       ) AS before_cursor
			FROM scored s
			""";

	private final JdbcClient jdbcClient;

	JdbcCreatorRankingSource(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<RankedCreator> findPage(long styleTagId, Position after, int limit) {
		return common(PAGE_SQL, styleTagId, after)
				.param("limit", limit)
				.query((rs, rowNum) -> new RankedCreator(
						rs.getLong("creator_id"),
						rs.getString("nickname"),
						rs.getBoolean("is_mentor"),
						rs.getLong("score_milli"),
						rs.getInt("counted_works"),
						rs.getObject("top_public_artwork_id") == null
								? null : rs.getLong("top_public_artwork_id")))
				.list();
	}

	@Override
	public RankingCounts count(long styleTagId, Position after) {
		return common(COUNT_SQL, styleTagId, after)
				.query((rs, rowNum) -> new RankingCounts(rs.getLong("total"), rs.getLong("before_cursor")))
				.single();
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
