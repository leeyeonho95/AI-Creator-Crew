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
