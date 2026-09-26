package com.ssafy.aicc.artwork.service;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 현재 사용자의 출품 작품 목록 — Artwork 표에서만 읽는다(MSA 4단계 🔴 수정).
 *
 * <p>4단계에 이 목록을 Evaluation 읽기 모델(비동기 relay)에서 만들었더니 숨김·제목·화풍을 바꾼 직후 1~3초 동안 옛 값이
 * 보였다. 목록과 작품 칸은 주인인 Artwork 가 자기 표로 만들고, Rating·경기 수·순위만 {@link ArtworkRatingLookup} 으로
 * 번호별로 붙인다({@link MyArtworkService}).
 *
 * <p>대표 화풍이 없는 작품(분류 전)과 공개 전·철회 작품은 뺀다. 최근 것이 위다.
 */
@Component
public class MyArtworkQuery {

	private static final String SQL = """
			SELECT artwork.id,
			       artwork.title,
			       COALESCE(artwork.image_thumb_object_key, artwork.image_object_key) AS image_object_key,
			       artwork.image_width,
			       artwork.image_height,
			       primary_style.tag_id AS style_id,
			       artwork.hidden,
			       artwork.created_at
			  FROM artworks artwork
			  JOIN artwork_tags primary_style
			    ON primary_style.artwork_id = artwork.id
			   AND primary_style.primary_style = true
			 WHERE artwork.creator_id = :creatorId
			   AND artwork.status = 'ACTIVE'
			   AND (CAST(:styleId AS bigint) IS NULL OR primary_style.tag_id = CAST(:styleId AS bigint))
			 ORDER BY artwork.created_at DESC, artwork.id DESC
			""";

	private final JdbcClient jdbcClient;

	MyArtworkQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/** 창작자의 출품작 전부. 거르기(순위권·측정 중)가 Evaluation 숫자에 달려 있어 페이지는 부른 쪽이 자른다 */
	public List<Row> findSubmitted(long creatorId, Long styleId) {
		return jdbcClient.sql(SQL)
				.param("creatorId", creatorId)
				.param("styleId", styleId)
				.query((rs, rowNum) -> new Row(
						rs.getLong("id"),
						rs.getString("title"),
						rs.getString("image_object_key"),
						rs.getInt("image_width"),
						rs.getInt("image_height"),
						rs.getLong("style_id"),
						rs.getBoolean("hidden"),
						rs.getObject("created_at", OffsetDateTime.class)))
				.list();
	}

	public enum Filter {
		ALL,
		RANKED,
		MEASURING,
		HIDDEN
	}

	public record Row(
			long artworkId,
			/** 작품 제목. 목록이 「사실적」 같은 화풍만 보여주고 있어서 어느 그림인지
			 *  구분이 안 됐다 (2026-09-23 피드백). 갤러리·순위표는 진작 제목을 쓴다 */
			String title,
			String imageObjectKey,
			int width,
			int height,
			long styleId,
			boolean hidden,
			OffsetDateTime createdAt
	) {
	}
}
