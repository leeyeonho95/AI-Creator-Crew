package com.ssafy.aicc.artwork.adapter;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.service.MyArtworkQuery;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

@Component
class JdbcMyArtworkQuery implements MyArtworkQuery {

	private static final String BASE_FROM = """
			FROM artworks artwork
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = artwork.id
			 AND primary_style.primary_style = true
			LEFT JOIN artwork_ratings rating ON rating.artwork_id = artwork.id
			WHERE artwork.creator_id = :creatorId
			  AND artwork.status = 'ACTIVE'
			""";

	private final JdbcClient jdbcClient;

	JdbcMyArtworkQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public Page findSubmitted(long creatorId, Long styleId, Filter filter, int offset, int limit) {
		String conditions = conditions(styleId, filter);
		long total = statement("SELECT COUNT(*) " + BASE_FROM + conditions, creatorId, styleId)
				.query(Long.class)
				.single();
		List<Row> rows = statement("""
				SELECT artwork.id,
				       artwork.title,
				       COALESCE(artwork.image_thumb_object_key, artwork.image_object_key)
				           AS image_object_key,
				       artwork.image_width,
				       artwork.image_height,
				       primary_style.tag_id AS style_id,
				       rating.rating_milli,
				       COALESCE(rating.comparison_count, 0) AS match_count,
				       artwork.hidden,
				       artwork.created_at
				""" + BASE_FROM + conditions + """
				ORDER BY artwork.created_at DESC, artwork.id DESC
				LIMIT :limit OFFSET :offset
				""", creatorId, styleId)
				.param("limit", limit)
				.param("offset", offset)
				.query((rs, rowNum) -> {
					long artworkId = rs.getLong("id");
					long matchCount = rs.getLong("match_count");
					long ratingMilli = rs.getObject("rating_milli") == null ? 0L : rs.getLong("rating_milli");
					return new Row(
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
		return new Page(rows, total);
	}

	private Integer styleRank(long artworkId, long matchCount) {
		if (!RatingDisclosure.rankEligible(matchCount)) {
			return null;
		}
		return jdbcClient.sql("""
				SELECT CAST(COUNT(*) AS integer)
				FROM artwork_ratings peer
				JOIN artworks peer_work
				  ON peer_work.id = peer.artwork_id
				 AND peer_work.status = 'ACTIVE'
				 AND peer_work.hidden = false
				JOIN artwork_tags peer_style
				  ON peer_style.artwork_id = peer_work.id
				 AND peer_style.primary_style = true
				JOIN artwork_ratings target ON target.artwork_id = :artworkId
				JOIN artwork_tags target_style
				  ON target_style.artwork_id = target.artwork_id
				 AND target_style.primary_style = true
				WHERE peer_style.tag_id = target_style.tag_id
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

	private String conditions(Long styleId, Filter filter) {
		StringBuilder sql = new StringBuilder();
		if (styleId != null) {
			sql.append(" AND primary_style.tag_id = :styleId\n");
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

	private JdbcClient.StatementSpec statement(String sql, long creatorId, Long styleId) {
		JdbcClient.StatementSpec statement = jdbcClient.sql(sql).param("creatorId", creatorId);
		return styleId == null ? statement : statement.param("styleId", styleId);
	}
}
