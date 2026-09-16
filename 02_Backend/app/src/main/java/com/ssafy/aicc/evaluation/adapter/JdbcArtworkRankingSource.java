package com.ssafy.aicc.evaluation.adapter;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.ArtworkRankingSource;
import com.ssafy.aicc.evaluation.application.RankingCounts;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * {@link ArtworkRankingSource}의 실제 구현. 자격 조건과 정렬은 두 쿼리가 완전히 같아야 한다 —
 * 어긋나면 `rank`가 실제 위치와 달라진다. 그래서 조건을 상수 하나로 공유한다.
 */
@Component
class JdbcArtworkRankingSource implements ArtworkRankingSource {

	/** 자격: 경기 20회 이상, 공개 상태, 대표 스타일 일치(RTG-04). */
	private static final String ELIGIBLE = """
			FROM artwork_ratings r
			JOIN artworks a
			  ON a.id = r.artwork_id
			 AND a.status = 'ACTIVE'
			 AND a.hidden = false
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			 AND primary_style.tag_id = :styleTagId
			WHERE r.comparison_count >= :minMatches
			""";

	private static final String PAGE_SQL = """
			SELECT r.artwork_id, r.rating_milli, r.wins, r.losses, r.comparison_count
			""" + ELIGIBLE + """
			  AND (
			        CAST(:cursorRating AS bigint) IS NULL
			     OR r.rating_milli < CAST(:cursorRating AS bigint)
			     OR (r.rating_milli = CAST(:cursorRating AS bigint)
			         AND r.artwork_id > CAST(:cursorArtworkId AS bigint))
			  )
			ORDER BY r.rating_milli DESC, r.artwork_id ASC
			LIMIT :limit
			""";

	/**
	 * 총수와 cursor까지의 개수를 한 번에 센다. cursor가 없으면 비교가 NULL이라 `before_cursor`가 0이다.
	 */
	private static final String COUNT_SQL = """
			SELECT COUNT(*) AS total,
			       COUNT(*) FILTER (
			           WHERE r.rating_milli > CAST(:cursorRating AS bigint)
			              OR (r.rating_milli = CAST(:cursorRating AS bigint)
			                  AND r.artwork_id <= CAST(:cursorArtworkId AS bigint))
			       ) AS before_cursor
			""" + ELIGIBLE;

	private final JdbcClient jdbcClient;

	JdbcArtworkRankingSource(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<RankedArtwork> findPage(long styleTagId, Position after, int limit) {
		return jdbcClient.sql(PAGE_SQL)
				.param("styleTagId", styleTagId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("cursorRating", after == null ? null : after.sortValue())
				.param("cursorArtworkId", after == null ? null : after.tieBreaker())
				.param("limit", limit)
				.query((rs, rowNum) -> new RankedArtwork(
						rs.getLong("artwork_id"),
						rs.getLong("rating_milli"),
						rs.getLong("wins"),
						rs.getLong("losses"),
						rs.getLong("comparison_count")))
				.list();
	}

	@Override
	public RankingCounts count(long styleTagId, Position after) {
		return jdbcClient.sql(COUNT_SQL)
				.param("styleTagId", styleTagId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("cursorRating", after == null ? null : after.sortValue())
				.param("cursorArtworkId", after == null ? null : after.tieBreaker())
				.query((rs, rowNum) -> new RankingCounts(rs.getLong("total"), rs.getLong("before_cursor")))
				.single();
	}
}
