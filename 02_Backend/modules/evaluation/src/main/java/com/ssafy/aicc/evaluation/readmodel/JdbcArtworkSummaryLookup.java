package com.ssafy.aicc.evaluation.readmodel;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.ImageUrlSigner;
import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;

/**
 * {@link ArtworkSummaryLookup}의 실제 구현. 이미지 URL은 artwork 모듈의 발급기가 만든 Presigned GET URL이며
 * 수명이 짧으므로(기본 10분) 호출할 때마다 새로 발급한다.
 */
@Component
public class JdbcArtworkSummaryLookup implements ArtworkSummaryLookup {

	private static final String SQL = """
			SELECT a.artwork_id AS id,
			       a.title,
			       -- 두 파생본을 같이 꺼낸다. 이 레코드가 격자(랭킹)와 큰 화면(투표)을 함께 먹인다.
			       -- 파생본이 없으면(V20 이전·생성 실패) 원본으로 떨어진다
			       COALESCE(a.thumb_object_key, a.image_object_key)  AS thumb_object_key,
			       COALESCE(a.medium_object_key, a.image_object_key) AS medium_object_key,
			       a.width AS image_width,
			       a.height AS image_height,
			       a.primary_style_id AS style_tag_id,
			       a.creator_id,
			       u.nickname,
			       u.is_mentor
			FROM candidate_artworks a
			JOIN member_profiles u ON u.user_id = a.creator_id
			WHERE a.artwork_id IN (:ids)
			  AND a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND a.deleted = false
			  AND a.primary_style_id IS NOT NULL
			""";

	private final JdbcClient jdbcClient;
	private final ImageUrlSigner imageUrlResolver;

	public JdbcArtworkSummaryLookup(JdbcClient jdbcClient, ImageUrlSigner imageUrlResolver) {
		this.jdbcClient = jdbcClient;
		this.imageUrlResolver = imageUrlResolver;
	}

	@Override
	public Map<Long, ArtworkSummary> findByIds(Collection<Long> artworkIds) {
		if (artworkIds == null || artworkIds.isEmpty()) {
			return Map.of();
		}
		List<ArtworkSummary> rows = jdbcClient.sql(SQL)
				.param("ids", List.copyOf(artworkIds))
				.query((rs, rowNum) -> new ArtworkSummary(
						rs.getLong("id"),
						rs.getString("title"),
						imageUrlResolver.resolve(rs.getString("thumb_object_key")),
						imageUrlResolver.resolve(rs.getString("medium_object_key")),
						rs.getInt("image_width"),
						rs.getInt("image_height"),
						rs.getLong("style_tag_id"),
						rs.getLong("creator_id"),
						rs.getString("nickname"),
						rs.getBoolean("is_mentor")
				))
				.list();
		Map<Long, ArtworkSummary> byId = new LinkedHashMap<>();
		for (ArtworkSummary row : rows) {
			byId.put(row.artworkId(), row);
		}
		return byId;
	}
}
