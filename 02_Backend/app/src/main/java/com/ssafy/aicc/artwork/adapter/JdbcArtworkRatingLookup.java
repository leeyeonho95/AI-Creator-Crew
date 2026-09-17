package com.ssafy.aicc.artwork.adapter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.evaluation.application.RankingCursor;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * {@link ArtworkRatingLookup}의 구현. artwork 모듈이 평가 모듈의 테이블을 직접 읽지 않도록 app에 둔다.
 * 평가 쪽의 {@code JdbcPairCandidateSource}가 반대 방향으로 `artworks`를 읽는 것과 같은 구조다.
 *
 * <p>공개 기준과 cursor 형식은 평가 모듈의 {@code RatingDisclosure}·{@code RankingCursor}를 그대로 쓴다.
 * 갤러리가 별도 기준을 갖지 않게 하려는 것이다 — 두 곳이 갈리면 같은 작품이 화면마다 다른 점수를 보인다.
 */
@Component
class JdbcArtworkRatingLookup implements ArtworkRatingLookup {

	/**
	 * 작품의 Rating과 대표 스타일 안에서의 위치. 순위는 `/api/rankings/works`와 같은 정렬·자격을 쓰므로
	 * 두 화면의 숫자가 어긋나지 않는다.
	 */
	private static final String SUMMARY_SQL = """
			WITH target AS (
			    SELECT r.artwork_id,
			           r.rating_milli,
			           r.wins,
			           r.comparison_count,
			           primary_style.tag_id AS style_tag_id
			    FROM artwork_ratings r
			    JOIN artwork_tags primary_style
			      ON primary_style.artwork_id = r.artwork_id
			     AND primary_style.primary_style = true
			    WHERE r.artwork_id = :artworkId
			)
			SELECT t.rating_milli,
			       t.wins,
			       t.comparison_count,
			       CASE WHEN t.comparison_count >= :minMatches THEN (
			           -- COUNT(*)는 bigint다. integer로 캐스트하지 않으면 JDBC가 Integer로 읽지 못한다.
			           SELECT CAST(COUNT(*) AS integer)
			           FROM artwork_ratings peer
			           JOIN artworks peer_work
			             ON peer_work.id = peer.artwork_id
			            AND peer_work.status = 'ACTIVE'
			            AND peer_work.hidden = false
			           JOIN artwork_tags peer_style
			             ON peer_style.artwork_id = peer_work.id
			            AND peer_style.primary_style = true
			            AND peer_style.tag_id = t.style_tag_id
			           WHERE peer.comparison_count >= :minMatches
			             AND (
			                   peer.rating_milli > t.rating_milli
			                OR (peer.rating_milli = t.rating_milli AND peer.artwork_id <= t.artwork_id)
			             )
			       ) END AS style_rank
			FROM target t
			""";

	/** 갤러리 `sort=rating`의 자격·필터. 목록과 집계가 같은 정의를 써야 `total`이 맞는다. */
	private static final String RATED_FROM = """
			FROM artwork_ratings r
			JOIN artworks a
			  ON a.id = r.artwork_id
			 AND a.status = 'ACTIVE'
			 AND a.hidden = false
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			WHERE r.comparison_count >= :minMatches
			""";

	private final JdbcClient jdbcClient;

	JdbcArtworkRatingLookup(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public Optional<RatingSummary> findSummary(long artworkId) {
		return jdbcClient.sql(SUMMARY_SQL)
				.param("artworkId", artworkId)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.query((rs, rowNum) -> {
					long matchCount = rs.getLong("comparison_count");
					return new RatingSummary(
							RatingDisclosure.publicPoints(rs.getLong("rating_milli"), matchCount),
							matchCount,
							RatingDisclosure.publicWinRate(rs.getLong("wins"), matchCount),
							// 20회 미만이면 랭킹에 없어 순위를 매길 수 없다. SQL의 CASE가 NULL을 준다.
							rs.getObject("style_rank", Integer.class));
				})
				.optional();
	}

	@Override
	public boolean hasAnyMatch(long artworkId) {
		return jdbcClient.sql("SELECT 1 FROM artwork_ratings WHERE artwork_id = :id AND comparison_count > 0")
				.param("id", artworkId)
				.query(Integer.class)
				.optional()
				.isPresent();
	}

	@Override
	public RatedPage findRankEligible(Long styleTagId, List<String> hashtagCodes, String cursor, int limit) {
		Position after = RankingCursor.decode(cursor);
		List<String> tags = hashtagCodes == null ? List.of() : hashtagCodes;

		long total = query(count(tags), styleTagId, tags, null, 0).query(Long.class).single();
		List<RatedRow> rows = query(page(tags), styleTagId, tags, after, limit + 1)
				.query((rs, rowNum) -> new RatedRow(rs.getLong("artwork_id"), rs.getLong("rating_milli")))
				.list();

		boolean hasNext = rows.size() > limit;
		List<RatedRow> pageRows = hasNext ? rows.subList(0, limit) : rows;
		List<Long> ids = new ArrayList<>(pageRows.size());
		for (RatedRow row : pageRows) {
			ids.add(row.artworkId());
		}
		String nextCursor = null;
		if (hasNext) {
			RatedRow last = pageRows.get(pageRows.size() - 1);
			nextCursor = RankingCursor.encode(last.ratingMilli(), last.artworkId());
		}
		return new RatedPage(ids, nextCursor, hasNext, total);
	}

	private String page(List<String> tags) {
		return """
				SELECT r.artwork_id, r.rating_milli
				""" + RATED_FROM + styleFilter() + tagFilter(tags) + """
				  AND (
				        CAST(:cursorRating AS bigint) IS NULL
				     OR r.rating_milli < CAST(:cursorRating AS bigint)
				     OR (r.rating_milli = CAST(:cursorRating AS bigint)
				         AND r.artwork_id > CAST(:cursorArtworkId AS bigint))
				  )
				ORDER BY r.rating_milli DESC, r.artwork_id ASC
				LIMIT :limit
				""";
	}

	private String count(List<String> tags) {
		return "SELECT COUNT(*) " + RATED_FROM + styleFilter() + tagFilter(tags);
	}

	/** `:styleTagId`가 null이면 조건이 사라지도록 SQL에서 처리한다. 분기마다 문장을 새로 만들지 않는다. */
	private String styleFilter() {
		return "  AND (CAST(:styleTagId AS bigint) IS NULL"
				+ " OR primary_style.tag_id = CAST(:styleTagId AS bigint))\n";
	}

	/** 해시태그는 선택한 것을 모두 가진 작품만 남긴다. 갤러리 최신순 필터와 같은 규칙이다. */
	private String tagFilter(List<String> tags) {
		if (tags.isEmpty()) {
			return "";
		}
		return """
				  AND a.id IN (
				      SELECT link.artwork_id
				      FROM artwork_tags link
				      JOIN tags tag ON tag.id = link.tag_id
				      WHERE tag.category = 'HASHTAG' AND tag.code IN (:tagCodes)
				      GROUP BY link.artwork_id
				      HAVING COUNT(DISTINCT tag.code) = :tagCount
				  )
				""";
	}

	private JdbcClient.StatementSpec query(
			String sql, Long styleTagId, List<String> tags, Position after, int limit) {
		JdbcClient.StatementSpec statement = jdbcClient.sql(sql)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("styleTagId", styleTagId);
		if (!tags.isEmpty()) {
			statement = statement.param("tagCodes", tags).param("tagCount", tags.size());
		}
		if (sql.contains(":cursorRating")) {
			statement = statement
					.param("cursorRating", after == null ? null : after.sortValue())
					.param("cursorArtworkId", after == null ? null : after.tieBreaker())
					.param("limit", limit);
		}
		return statement;
	}

	private record RatedRow(long artworkId, long ratingMilli) {
	}
}
