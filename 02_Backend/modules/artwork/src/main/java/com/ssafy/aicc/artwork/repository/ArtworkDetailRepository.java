package com.ssafy.aicc.artwork.repository;

import java.sql.Array;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ArtworkDetailRepository {

	private final JdbcClient jdbcClient;

	public ArtworkDetailRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	public Optional<ArtworkDetailRow> findPublicById(long artworkId) {
		return jdbcClient.sql("""
				SELECT a.id,
				       a.title,
				       a.creator_id,
				       u.nickname,
				       u.is_mentor,
				       -- 상세는 한 장을 크게 본다. 원본이 아니라 중간본이다.
				       -- 원본은 다운로드(`/works/{id}/download`)에서만 나간다
				       COALESCE(a.image_medium_object_key, a.image_object_key) AS image_object_key,
				       a.image_width,
				       a.image_height,
				       a.intention_description,
				       primary_style.tag_id,
				       ARRAY(
				           SELECT secondary.tag_id::text
				           FROM artwork_tags secondary
				           JOIN tags style ON style.id = secondary.tag_id
				           WHERE secondary.artwork_id = a.id
				             AND style.category = 'STYLE'
				             AND secondary.primary_style = false
				           ORDER BY secondary.created_at, secondary.tag_id
				           LIMIT 2
				       ) AS sub_style_ids,
				       ARRAY(
				           SELECT hashtag.display_name
				           FROM artwork_tags hashtag_link
				           JOIN tags hashtag ON hashtag.id = hashtag_link.tag_id
				           WHERE hashtag_link.artwork_id = a.id
				             AND hashtag.category = 'HASHTAG'
				           ORDER BY hashtag.display_name, hashtag.id
				       ) AS hashtags,
				       metadata.prompt,
				       metadata.model_name,
				       metadata.prompt_visibility,
				       metadata.prompt_price_raw,
				       a.created_at
				FROM artworks a
				JOIN users u ON u.id = a.creator_id
				JOIN artwork_tags primary_style
				  ON primary_style.artwork_id = a.id
				 AND primary_style.primary_style = true
				JOIN tags primary_style_tag
				  ON primary_style_tag.id = primary_style.tag_id
				 AND primary_style_tag.category = 'STYLE'
				LEFT JOIN artwork_generation_metadata metadata ON metadata.artwork_id = a.id
				WHERE a.id = :artworkId
				  AND a.status = 'ACTIVE'
				  AND a.hidden = false
				""")
				.param("artworkId", artworkId)
				.query((rs, rowNum) -> new ArtworkDetailRow(
						rs.getLong("id"),
						rs.getString("title"),
						rs.getLong("creator_id"),
						rs.getString("nickname"),
						rs.getBoolean("is_mentor"),
						rs.getString("image_object_key"),
						rs.getInt("image_width"),
						rs.getInt("image_height"),
						rs.getString("intention_description"),
						rs.getLong("tag_id"),
						strings(rs.getArray("sub_style_ids")),
						strings(rs.getArray("hashtags")),
						rs.getString("prompt"),
						rs.getString("model_name"),
						rs.getString("prompt_visibility"),
						rs.getBigDecimal("prompt_price_raw") == null
								? null
								: rs.getBigDecimal("prompt_price_raw").toBigIntegerExact(),
						rs.getObject("created_at", java.time.OffsetDateTime.class)
				))
				.optional();
	}

	public Optional<ArtworkDownloadRow> findPublicDownloadById(long artworkId) {
		return jdbcClient.sql("""
				SELECT image_object_key, image_original_filename, image_content_type
				FROM artworks
				WHERE id = :artworkId
				  AND status = 'ACTIVE'
				  AND hidden = false
				""")
				.param("artworkId", artworkId)
				.query((rs, rowNum) -> new ArtworkDownloadRow(
						rs.getString("image_object_key"),
						rs.getString("image_original_filename"),
						rs.getString("image_content_type")
				))
				.optional();
	}

	private static List<String> strings(Array array) throws SQLException {
		return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
	}
}
