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
				SELECT a.id, a.title,
				       -- 파생 썸네일이 있으면 그것을, 없으면 원본을(V20 이전 작품·생성 실패)
				       COALESCE(a.image_thumb_object_key, a.image_object_key) AS image_object_key,
				       a.image_width, a.image_height,
				       primary_style.tag_id, a.creator_id, creator.nickname, a.created_at
				FROM artworks a
				JOIN creator_profiles creator ON creator.user_id = a.creator_id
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
				rs.getLong("id"),
				rs.getString("title"),
				rs.getString("image_object_key"),
				rs.getInt("image_width"),
				rs.getInt("image_height"),
				rs.getLong("tag_id"),
				rs.getLong("creator_id"),
				rs.getString("nickname"),
				rs.getObject("created_at", OffsetDateTime.class)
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

	/**
	 * ID 목록으로 공개 작품을 읽는다. Rating 정렬(`sort=rating`)은 순서를 평가 쪽에서 받아 오므로
	 * 여기서는 정렬하지 않는다. 호출자가 받은 순서대로 다시 배열해야 한다.
	 */
	public List<GalleryArtworkRow> findPublicByIds(List<Long> artworkIds) {
		if (artworkIds.isEmpty()) {
			return List.of();
		}
		return jdbcClient.sql("""
				SELECT a.id, a.title,
				       COALESCE(a.image_thumb_object_key, a.image_object_key) AS image_object_key,
				       a.image_width, a.image_height,
				       primary_style.tag_id, a.creator_id, creator.nickname, a.created_at
				FROM artworks a
				JOIN creator_profiles creator ON creator.user_id = a.creator_id
				JOIN artwork_tags primary_style
				  ON primary_style.artwork_id = a.id AND primary_style.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false
				  AND a.id IN (:artworkIds)
				""")
				.param("artworkIds", artworkIds)
				.query((rs, rowNum) -> new GalleryArtworkRow(
						rs.getLong("id"),
						rs.getString("title"),
						rs.getString("image_object_key"),
						rs.getInt("image_width"),
						rs.getInt("image_height"),
						rs.getLong("tag_id"),
						rs.getLong("creator_id"),
						rs.getString("nickname"),
						rs.getObject("created_at", OffsetDateTime.class)
				))
				.list();
	}
}
