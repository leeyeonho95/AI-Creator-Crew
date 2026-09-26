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

	/**
	 * 작품 상세 한 건. 공개된 작품은 누구에게나, 숨긴 작품은 <b>창작자에게만</b> 보인다.
	 *
	 * <p>숨김은 「공개 갤러리와 투표 후보에서 빼는 것」이고 삭제가 아니다(WRK-12). 그런데
	 * 상세까지 창작자에게 막으면 <b>숨긴 작품을 되돌릴 자리가 없어진다</b> — 상세의
	 * 「다시 보이기」 버튼을 누르려면 그 화면이 떠 있어야 하는데, 숨긴 직후 재조회가 404 가
	 * 되어 화면이 NotFound 로 바뀌었다. 단방향 동작이었다.
	 *
	 * <p>갤러리 목록(`findPublic*`)은 그대로 둔다. 창작자에게도 자기 숨긴 작품이 격자에
	 * 섞여 나오면 무엇이 공개 중인지 알 수 없다.
	 *
	 * @param viewerId 로그인한 사용자. 비로그인은 {@code null} — 그때는 공개 작품만 나온다
	 */
	public Optional<ArtworkDetailRow> findViewableById(long artworkId, Long viewerId) {
		return jdbcClient.sql("""
				SELECT a.id,
				       a.title,
				       a.creator_id,
				       a.hidden,
				       u.nickname,
				       u.is_mentor,
				       -- 창작자 사진. **키만 가져온다** — 주소로 푸는 일은 해결기를 든
				       -- ArtworkCatalogService 가 한다. 비공개 버킷이라 서명이 붙고
				       -- 서명은 만료되므로 여기서 미리 만들어 둘 수 없다
				       u.profile_image,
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
				JOIN creator_profiles u ON u.user_id = a.creator_id
				JOIN artwork_tags primary_style
				  ON primary_style.artwork_id = a.id
				 AND primary_style.primary_style = true
				JOIN tags primary_style_tag
				  ON primary_style_tag.id = primary_style.tag_id
				 AND primary_style_tag.category = 'STYLE'
				LEFT JOIN artwork_generation_metadata metadata ON metadata.artwork_id = a.id
				WHERE a.id = :artworkId
				  AND a.status = 'ACTIVE'
				  AND (a.hidden = false OR a.creator_id = :viewerId)
				""")
				.param("artworkId", artworkId)
				/* 비로그인일 때 NULL 을 바인딩하지 않는다. 타입 없는 NULL 을 비교에 넣으면
				   드라이버에 따라 「파라미터 타입을 알 수 없다」로 터진다. id 는 양수라
				   -1 이면 어느 행과도 안 맞는다 — 결과는 「공개 작품만」으로 같다 */
				.param("viewerId", viewerId == null ? -1L : viewerId)
				.query((rs, rowNum) -> new ArtworkDetailRow(
						rs.getLong("id"),
						rs.getString("title"),
						rs.getLong("creator_id"),
						rs.getString("nickname"),
						rs.getBoolean("is_mentor"),
						rs.getString("profile_image"),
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
						rs.getObject("created_at", java.time.OffsetDateTime.class),
						rs.getBoolean("hidden")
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
