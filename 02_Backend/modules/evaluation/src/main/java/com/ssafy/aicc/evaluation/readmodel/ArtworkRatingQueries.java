package com.ssafy.aicc.evaluation.readmodel;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.RankingCursor;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * 작품 화면(Artwork)이 붙이는 Evaluation 값 — 작품 Rating 요약, 갤러리 {@code sort=rating} 페이지, 창작자의 출품작 목록
 * (MSA 4단계). 작품 정보는 Evaluation 후보 읽기 모델({@code candidate_artworks}, V43)에서 읽는다 — artwork 표를 JOIN
 * 하지 않는다. 같은 app 안의 Artwork 는 이 클래스를 바로 부르고, 떨어진 artwork-service 는 내부 API 로 부른다.
 *
 * <p>공개 기준과 cursor 형식은 {@code RatingDisclosure}·{@code RankingCursor} 를 그대로 쓴다. 갤러리·내 작품·랭킹의
 * 숫자가 갈리지 않게 한 곳에서 정한다(3b 까지 app 의 {@code JdbcArtworkRatingLookup}·{@code JdbcMyArtworkQuery} 가 하던 일).
 */
@Component
public class ArtworkRatingQueries {

	/**
	 * 작품의 Rating 과 대표 스타일 안에서의 위치. 순위는 {@code /api/rankings/works} 와 같은 정렬·자격을 쓴다.
	 */
	private static final String SUMMARY_SQL = """
			WITH target AS (
			    SELECT r.artwork_id,
			           r.rating_milli,
			           r.wins,
			           r.comparison_count,
			           c.primary_style_id AS style_tag_id
			    FROM artwork_ratings r
			    JOIN candidate_artworks c
			      ON c.artwork_id = r.artwork_id
			     AND c.primary_style_id IS NOT NULL
			     AND c.deleted = false
			    WHERE r.artwork_id = :artworkId
			)
			SELECT t.rating_milli,
			       t.wins,
			       t.comparison_count,
			       CASE WHEN t.comparison_count >= :minMatches THEN (
			           -- COUNT(*)는 bigint다. integer로 캐스트하지 않으면 JDBC가 Integer로 읽지 못한다.
			           SELECT CAST(COUNT(*) AS integer)
			           FROM artwork_ratings peer
			           JOIN candidate_artworks peer_work
			             ON peer_work.artwork_id = peer.artwork_id
			            AND peer_work.status = 'ACTIVE'
			            AND peer_work.hidden = false
			            AND peer_work.deleted = false
			            AND peer_work.primary_style_id = t.style_tag_id
			           WHERE peer.comparison_count >= :minMatches
			             AND (
			                   peer.rating_milli > t.rating_milli
			                OR (peer.rating_milli = t.rating_milli AND peer.artwork_id <= t.artwork_id)
			             )
			       ) END AS style_rank
			FROM target t
			""";

	/** 갤러리 {@code sort=rating} 의 자격·필터. 목록과 집계가 같은 정의를 써야 {@code total} 이 맞는다. */
	private static final String RATED_FROM = """
			FROM artwork_ratings r
			JOIN candidate_artworks a
			  ON a.artwork_id = r.artwork_id
			 AND a.status = 'ACTIVE'
			 AND a.hidden = false
			 AND a.deleted = false
			 AND a.primary_style_id IS NOT NULL
			WHERE r.comparison_count >= :minMatches
			""";

	private static final String SUBMITTED_FROM = """
			FROM candidate_artworks artwork
			LEFT JOIN artwork_ratings rating ON rating.artwork_id = artwork.artwork_id
			WHERE artwork.creator_id = :creatorId
			  AND artwork.status = 'ACTIVE'
			  AND artwork.deleted = false
			  AND artwork.primary_style_id IS NOT NULL
			""";

	private final JdbcClient jdbc;

	ArtworkRatingQueries(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 행이 없으면(경기 0회) 비어 있다 */
	public Optional<RatingSummary> summary(long artworkId) {
		return jdbc.sql(SUMMARY_SQL)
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

	public boolean hasAnyMatch(long artworkId) {
		return jdbc.sql("SELECT 1 FROM artwork_ratings WHERE artwork_id = :id AND comparison_count > 0")
				.param("id", artworkId)
				.query(Integer.class)
				.optional()
				.isPresent();
	}

	/**
	 * Rating 내림차순 작품 한 페이지. <b>경기 20회 이상만</b> 담는다(RTG-02·04). 해시태그는 고른 것을 모두 가진 작품만.
	 *
	 * @param cursor 앞 응답의 {@code nextCursor}. 형식이 틀리면 400
	 */
	public RatedPage rankEligible(Long styleTagId, List<String> hashtagCodes, String cursor, int limit) {
		Position after = RankingCursor.decode(cursor);
		List<String> tags = hashtagCodes == null ? List.of() : List.copyOf(hashtagCodes);
		long total = rated("SELECT COUNT(*) " + RATED_FROM + filters(tags), styleTagId, tags, null, 0)
				.query(Long.class).single();
		List<RatedRow> rows = rated("""
				SELECT r.artwork_id, r.rating_milli
				""" + RATED_FROM + filters(tags) + """
				  AND (
				        CAST(:cursorRating AS bigint) IS NULL
				     OR r.rating_milli < CAST(:cursorRating AS bigint)
				     OR (r.rating_milli = CAST(:cursorRating AS bigint)
				         AND r.artwork_id > CAST(:cursorArtworkId AS bigint))
				  )
				ORDER BY r.rating_milli DESC, r.artwork_id ASC
				LIMIT :limit
				""", styleTagId, tags, after, limit + 1)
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

	/** 창작자의 공개 출품작(숨김 포함). 최근 것이 위다 */
	public SubmittedPage submitted(long creatorId, Long styleId, SubmittedFilter filter, int offset, int limit) {
		String conditions = conditions(styleId, filter);
		long total = submittedStatement("SELECT COUNT(*) " + SUBMITTED_FROM + conditions, creatorId, styleId)
				.query(Long.class).single();
		List<SubmittedRow> rows = submittedStatement("""
				SELECT artwork.artwork_id AS id,
				       artwork.title,
				       COALESCE(artwork.thumb_object_key, artwork.image_object_key) AS image_object_key,
				       artwork.width AS image_width,
				       artwork.height AS image_height,
				       artwork.primary_style_id AS style_id,
				       rating.rating_milli,
				       COALESCE(rating.comparison_count, 0) AS match_count,
				       artwork.hidden,
				       artwork.created_at
				""" + SUBMITTED_FROM + conditions + """
				ORDER BY artwork.created_at DESC, artwork.artwork_id DESC
				LIMIT :limit OFFSET :offset
				""", creatorId, styleId)
				.param("limit", limit)
				.param("offset", offset)
				.query((rs, rowNum) -> {
					long artworkId = rs.getLong("id");
					long matchCount = rs.getLong("match_count");
					long ratingMilli = rs.getObject("rating_milli") == null ? 0L : rs.getLong("rating_milli");
					return new SubmittedRow(
							artworkId,
							rs.getString("title"),
							rs.getString("image_object_key"),
							rs.getInt("image_width"),
							rs.getInt("image_height"),
							rs.getLong("style_id"),
							RatingDisclosure.publicPoints(ratingMilli, matchCount),
							matchCount,
							styleRank(artworkId, matchCount),
							rs.getBoolean("hidden"),
							rs.getObject("created_at", OffsetDateTime.class));
				})
				.list();
		return new SubmittedPage(rows, total);
	}

	private Integer styleRank(long artworkId, long matchCount) {
		if (!RatingDisclosure.rankEligible(matchCount)) {
			return null;
		}
		return jdbc.sql("""
				SELECT CAST(COUNT(*) AS integer)
				FROM artwork_ratings peer
				JOIN candidate_artworks peer_work
				  ON peer_work.artwork_id = peer.artwork_id
				 AND peer_work.status = 'ACTIVE'
				 AND peer_work.hidden = false
				 AND peer_work.deleted = false
				JOIN artwork_ratings target ON target.artwork_id = :artworkId
				JOIN candidate_artworks target_work ON target_work.artwork_id = target.artwork_id
				WHERE peer_work.primary_style_id = target_work.primary_style_id
				  AND peer.comparison_count >= :rankThreshold
				  AND (
				        peer.rating_milli > target.rating_milli
				     OR (peer.rating_milli = target.rating_milli AND peer.artwork_id <= target.artwork_id)
				  )
				""")
				.param("artworkId", artworkId)
				.param("rankThreshold", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.query(Integer.class)
				.single();
	}

	/** {@code :styleTagId} 가 null 이면 조건이 사라진다. 해시태그는 고른 것을 모두 가진 작품만 */
	private static String filters(List<String> tags) {
		String style = "  AND (CAST(:styleTagId AS bigint) IS NULL OR a.primary_style_id = CAST(:styleTagId AS bigint))\n";
		return tags.isEmpty() ? style : style + "  AND a.hashtag_codes @> CAST(:tagCodes AS text[])\n";
	}

	private JdbcClient.StatementSpec rated(String sql, Long styleTagId, List<String> tags, Position after, int limit) {
		JdbcClient.StatementSpec statement = jdbc.sql(sql)
				.param("minMatches", RatingDisclosure.RANK_ELIGIBLE_FROM)
				.param("styleTagId", styleTagId);
		if (!tags.isEmpty()) {
			statement = statement.param("tagCodes", tags.stream().distinct().toArray(String[]::new));
		}
		if (sql.contains(":cursorRating")) {
			statement = statement
					.param("cursorRating", after == null ? null : after.sortValue())
					.param("cursorArtworkId", after == null ? null : after.tieBreaker())
					.param("limit", limit);
		}
		return statement;
	}

	private static String conditions(Long styleId, SubmittedFilter filter) {
		StringBuilder sql = new StringBuilder();
		if (styleId != null) {
			sql.append(" AND artwork.primary_style_id = :styleId\n");
		}
		switch (filter) {
			case ALL -> { }
			case RANKED -> sql.append(" AND artwork.hidden = false AND rating.comparison_count >= ")
					.append(RatingDisclosure.RANK_ELIGIBLE_FROM).append('\n');
			case MEASURING -> sql.append(" AND COALESCE(rating.comparison_count, 0) < ")
					.append(RatingDisclosure.VISIBLE_FROM).append('\n');
			case HIDDEN -> sql.append(" AND artwork.hidden = true\n");
		}
		return sql.toString();
	}

	private JdbcClient.StatementSpec submittedStatement(String sql, long creatorId, Long styleId) {
		JdbcClient.StatementSpec statement = jdbc.sql(sql).param("creatorId", creatorId);
		return styleId == null ? statement : statement.param("styleId", styleId);
	}

	private record RatedRow(long artworkId, long ratingMilli) {
	}

	/**
	 * @param rating    경기 10회 미만이면 null
	 * @param winRate   경기 10회 미만이면 null
	 * @param styleRank 대표 스타일 안에서의 순위. 경기 20회 미만이면 null
	 */
	public record RatingSummary(Integer rating, long matchCount, Double winRate, Integer styleRank) {
	}

	/** @param artworkIds Rating 내림차순 */
	public record RatedPage(List<Long> artworkIds, String nextCursor, boolean hasNext, long total) {
	}

	public enum SubmittedFilter {
		ALL,
		RANKED,
		MEASURING,
		HIDDEN
	}

	public record SubmittedRow(long artworkId, String title, String imageObjectKey, int width, int height, long styleId,
			Integer rating, long matchCount, Integer styleRank, boolean hidden, OffsetDateTime createdAt) {
	}

	public record SubmittedPage(List<SubmittedRow> rows, long total) {
	}
}
