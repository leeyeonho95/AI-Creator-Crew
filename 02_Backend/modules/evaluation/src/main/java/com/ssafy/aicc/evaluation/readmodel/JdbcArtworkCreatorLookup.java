package com.ssafy.aicc.evaluation.readmodel;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.ImageUrlSigner;
import com.ssafy.aicc.evaluation.application.ArtworkCreatorLookup;

/**
 * {@link ArtworkCreatorLookup}의 실제 구현.
 *
 * <p>{@code JdbcArtworkSummaryLookup}과 달리 <b>공개 여부로 거르지 않는다.</b> 점수를 내는 데
 * 쓰이므로 숨김·내려간 작품도 나와야 한다 — 그 달에 이미 치른 경기는 숨긴다고 없어지지 않는다.
 * 대신 {@code displayable}을 같이 돌려줘서 대표 작품 썸네일만 공개 작품에서 고르게 한다.
 *
 * <p>대표 스타일 조인도 하지 않는다. 어느 스타일의 경기였는지는 {@code votes.style_tag_id}가
 * 이미 걸러줬고, 여기서 다시 거르면 대표 스타일을 바꾼 작품이 점수에서 빠진다.
 */
@Component
class JdbcArtworkCreatorLookup implements ArtworkCreatorLookup {

	private static final String SQL = """
			SELECT a.artwork_id AS id,
			       a.creator_id,
			       u.nickname,
			       u.is_mentor,
			       u.profile_image,
			       (a.status = 'ACTIVE' AND a.hidden = false) AS displayable
			  FROM candidate_artworks a
			  JOIN member_profiles u ON u.user_id = a.creator_id
			 WHERE a.artwork_id IN (:ids)
			   AND a.deleted = false
			""";

	private final JdbcClient jdbcClient;
	/** 프로필 사진도 비공개 버킷이라 주소에 서명이 붙는다. 작품 썸네일과 같은 해결기를 쓴다 */
	private final ImageUrlSigner imageUrlResolver;

	JdbcArtworkCreatorLookup(JdbcClient jdbcClient, ImageUrlSigner imageUrlResolver) {
		this.jdbcClient = jdbcClient;
		this.imageUrlResolver = imageUrlResolver;
	}

	/** 안 올린 사람은 null 이다. 화면이 닉네임 첫 글자로 떨어진다 */
	private String profileImage(String key) {
		return key == null || key.isBlank() ? null : imageUrlResolver.resolve(key);
	}

	@Override
	public Map<Long, ArtworkCreator> findCreators(Collection<Long> artworkIds) {
		if (artworkIds == null || artworkIds.isEmpty()) {
			return Map.of();
		}
		List<ArtworkCreator> rows = jdbcClient.sql(SQL)
				.param("ids", List.copyOf(artworkIds))
				.query((rs, rowNum) -> new ArtworkCreator(
						rs.getLong("id"),
						rs.getLong("creator_id"),
						rs.getString("nickname"),
						rs.getBoolean("is_mentor"),
						profileImage(rs.getString("profile_image")),
						rs.getBoolean("displayable")))
				.list();

		Map<Long, ArtworkCreator> byId = new LinkedHashMap<>(rows.size());
		for (ArtworkCreator row : rows) {
			byId.put(row.artworkId(), row);
		}
		return byId;
	}
}
