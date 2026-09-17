package com.ssafy.aicc.evaluation.adapter;

import java.util.List;
import java.util.Optional;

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

	/**
	 * 랭킹에 오를 수 있는 작품의 공개 조건. `PENDING_SQL`도 같은 문자열을 써야 한다 — 두 정의가 어긋나면
	 * api.md 3.4의 불변식("자격을 채운 작품은 pending에 없고, 못 채운 작품은 best가 될 수 없다")이
	 * 조용히 깨진다.
	 */
	private static final String DISPLAYABLE = """
			 AND a.status = 'ACTIVE'
			 AND a.hidden = false
			""";

	/** 자격: 경기 20회 이상, 공개 상태, 대표 스타일 일치(RTG-04). */
	private static final String ELIGIBLE = """
			FROM artwork_ratings r
			JOIN artworks a
			  ON a.id = r.artwork_id
			""" + DISPLAYABLE + """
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

	/** 자격 작품 중 그 창작자의 최고점. 정렬은 목록과 같다. */
	private static final String BEST_SQL = """
			SELECT r.artwork_id, r.rating_milli, r.wins, r.losses, r.comparison_count
			""" + ELIGIBLE + """
			  AND a.creator_id = :creatorId
			ORDER BY r.rating_milli DESC, r.artwork_id ASC
			LIMIT 1
			""";

	/**
	 * 아직 자격을 못 채운 공개 작품. `artwork_ratings` 행이 없는 작품도 세야 하므로 LEFT JOIN이다.
	 * 숨긴 작품은 애초에 랭킹에 오르지 못하므로 "몇 경기 더 필요한가"에 넣지 않는다.
	 */
	private static final String PENDING_SQL = """
			SELECT COUNT(*) AS works,
			       COALESCE(SUM(:minMatches - COALESCE(r.comparison_count, 0)), 0) AS matches_needed
			FROM artworks a
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			 AND primary_style.tag_id = :styleTagId
			LEFT JOIN artwork_ratings r ON r.artwork_id = a.id
			WHERE a.creator_id = :creatorId
			""" + DISPLAYABLE + """
			  AND COALESCE(r.comparison_count, 0) < :minMatches
			""";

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

	@Override
	public Optional<RankedArtwork> findBestOf(long styleTagId, long creatorId) {
		return jdbcClient.sql(BEST_SQL)
				.param("styleTagId", styleTagId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("creatorId", creatorId)
				.query((rs, rowNum) -> new RankedArtwork(
						rs.getLong("artwork_id"),
						rs.getLong("rating_milli"),
						rs.getLong("wins"),
						rs.getLong("losses"),
						rs.getLong("comparison_count")))
				.optional();
	}

	@Override
	public PendingWorks countPending(long styleTagId, long creatorId) {
		return jdbcClient.sql(PENDING_SQL)
				.param("styleTagId", styleTagId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("creatorId", creatorId)
				.query((rs, rowNum) -> new PendingWorks(rs.getInt("works"), rs.getLong("matches_needed")))
				.single();
	}
}
