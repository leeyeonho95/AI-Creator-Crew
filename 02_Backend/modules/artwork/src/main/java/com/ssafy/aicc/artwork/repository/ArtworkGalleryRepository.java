package com.ssafy.aicc.artwork.repository;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ArtworkGalleryRepository {

	private final JdbcClient jdbcClient;

	public ArtworkGalleryRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	public List<GalleryArtworkRow> findNewest(Long styleId, List<String> tagCodes, OffsetDateTime cursorCreatedAt, Long cursorId, int limit) {
		StringBuilder sql = new StringBuilder("""
				SELECT a.id, a.image_object_key, a.image_width, a.image_height, primary_style.tag_id, a.created_at
				FROM artworks a
				JOIN artwork_tags primary_style ON primary_style.artwork_id = a.id AND primary_style.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false
				""");
		var statement = jdbcClient.sql(sql.toString());
		if (styleId != null) {
			sql.append(" AND primary_style.tag_id = :styleId");
		}
		if (!tagCodes.isEmpty()) {
			sql.append(" AND a.id IN (SELECT at.artwork_id FROM artwork_tags at JOIN tags t ON t.id = at.tag_id WHERE t.category = 'HASHTAG' AND t.code IN (:tagCodes) GROUP BY at.artwork_id HAVING COUNT(DISTINCT t.code) = :tagCount)");
		}
		if (cursorCreatedAt != null) {
			sql.append(" AND (a.created_at, a.id) < (:cursorCreatedAt, :cursorId)");
		}
		sql.append(" ORDER BY a.created_at DESC, a.id DESC LIMIT :limit");
		statement = jdbcClient.sql(sql.toString());
		if (styleId != null) statement.param("styleId", styleId);
		if (!tagCodes.isEmpty()) statement.param("tagCodes", tagCodes).param("tagCount", tagCodes.size());
		if (cursorCreatedAt != null) statement.param("cursorCreatedAt", cursorCreatedAt).param("cursorId", cursorId);
		return statement.param("limit", limit).query((rs, rowNum) -> new GalleryArtworkRow(
				rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getInt(4), rs.getLong(5), rs.getObject(6, OffsetDateTime.class)
		)).list();
	}

	public long countPublic(Long styleId, List<String> tagCodes) {
		StringBuilder sql = new StringBuilder("""
				SELECT COUNT(*) FROM artworks a
				JOIN artwork_tags primary_style ON primary_style.artwork_id = a.id AND primary_style.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false
				""");
		if (styleId != null) sql.append(" AND primary_style.tag_id = :styleId");
		if (!tagCodes.isEmpty()) sql.append(" AND a.id IN (SELECT at.artwork_id FROM artwork_tags at JOIN tags t ON t.id = at.tag_id WHERE t.category = 'HASHTAG' AND t.code IN (:tagCodes) GROUP BY at.artwork_id HAVING COUNT(DISTINCT t.code) = :tagCount)");
		var statement = jdbcClient.sql(sql.toString());
		if (styleId != null) statement.param("styleId", styleId);
		if (!tagCodes.isEmpty()) statement.param("tagCodes", tagCodes).param("tagCount", tagCodes.size());
		return statement.query(Long.class).single();
	}
}
