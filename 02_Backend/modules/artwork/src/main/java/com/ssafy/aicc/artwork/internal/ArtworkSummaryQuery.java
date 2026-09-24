package com.ssafy.aicc.artwork.internal;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 다른 서비스가 작품을 표시·판정할 때 쓰는 요약(MSA 3a). Artwork 소유 표만 읽는다.
 *
 * <p>상태·숨김을 거르지 않는다 — 부른 쪽이 "지금 공개인지"를 스스로 판단하도록 그대로 준다(평가 기록·출품 결과처럼
 * 내려간 작품도 보여야 하는 화면이 있다). 창작자 닉네임은 싣지 않는다. 각 서비스가 자기 사용자 읽기 모델로 붙인다.
 *
 * <p>app 단독에서는 Mentoring 의 같은 프로세스 조립이 이 조회를 바로 부른다(내부 API 와 같은 결과).
 */
@Component
public class ArtworkSummaryQuery {

	private static final String SQL = """
			SELECT a.id, a.creator_id, a.title, a.status, a.hidden, a.origin,
			       (SELECT t.tag_id FROM artwork_tags t
			         WHERE t.artwork_id = a.id AND t.primary_style ORDER BY t.tag_id LIMIT 1) AS primary_style_id,
			       a.image_object_key, a.image_thumb_object_key, a.image_medium_object_key,
			       a.image_width, a.image_height, a.created_at
			  FROM artworks a
			 WHERE a.id IN (:ids)
			 ORDER BY a.id
			""";

	private final JdbcClient jdbc;

	ArtworkSummaryQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Summary> find(Collection<Long> artworkIds) {
		if (artworkIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql(SQL)
				.param("ids", artworkIds)
				.query((row, index) -> new Summary(
						Long.toString(row.getLong("id")),
						Long.toString(row.getLong("creator_id")),
						row.getString("title"),
						row.getString("status"),
						row.getBoolean("hidden"),
						row.getString("origin"),
						row.getObject("primary_style_id") == null ? null : Long.toString(row.getLong("primary_style_id")),
						row.getString("image_object_key"),
						row.getString("image_thumb_object_key"),
						row.getString("image_medium_object_key"),
						row.getObject("image_width", Integer.class),
						row.getObject("image_height", Integer.class),
						row.getObject("created_at", OffsetDateTime.class)))
				.list();
	}

	/** 번호는 문자열로 준다 — 브라우저까지 가는 값과 같은 규칙이고 JS 정수 범위를 넘지 않게 한다 */
	public record Summary(
			String artworkId,
			String creatorId,
			String title,
			String status,
			boolean hidden,
			String origin,
			String primaryStyleId,
			String imageObjectKey,
			String thumbObjectKey,
			String mediumObjectKey,
			Integer width,
			Integer height,
			OffsetDateTime createdAt
	) {
	}
}
