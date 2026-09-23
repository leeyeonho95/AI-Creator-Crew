package com.ssafy.aicc.report.adapter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.report.service.WorkReportQuery;

@Component
class JdbcWorkReportQuery implements WorkReportQuery {

	/**
	 * 리포트 머리.
	 *
	 * <p>레이팅 행은 <b>없을 수 있다</b>. 올리자마자 한 판도 안 치른 작품이다 — LEFT JOIN 으로
	 * 받아 0 으로 읽는다. INNER 로 묶으면 그 작품의 리포트가 404 가 된다.
	 */
	private static final String HEAD = """
			SELECT a.id                                                        AS artwork_id,
			       COALESCE(a.image_thumb_object_key, a.image_object_key)      AS object_key,
			       s.tag_id                                                    AS style_tag_id,
			       COALESCE(r.rating_milli, 0)                                 AS rating_milli,
			       COALESCE(r.wins, 0)                                         AS wins,
			       COALESCE(r.losses, 0)                                       AS losses,
			       COALESCE(r.comparison_count, 0)                             AS match_count
			  FROM artworks a
			  JOIN artwork_tags s ON s.artwork_id = a.id AND s.primary_style = true
			  LEFT JOIN artwork_ratings r ON r.artwork_id = a.id
			 WHERE a.id = :artworkId
			   AND a.creator_id = :ownerId
			   AND a.status = 'ACTIVE'
			""";

	/**
	 * 경기 전부.
	 *
	 * <p><b>{@code rating_history} 를 두 번 건다.</b> 한 투표에 두 줄(내 것·상대 것)이 있어서,
	 * 같은 {@code vote_id} 의 다른 작품 줄을 붙이면 상대와 그때의 레이팅이 한꺼번에 나온다.
	 * {@code votes} 는 시각 때문에만 붙인다.
	 *
	 * <p>순서는 {@code processing_sequence} 다. 같은 초에 여러 판이 처리되면 시각으로는 순서가
	 * 갈리지 않는다 — 레이팅이 적용된 순서가 정본이다.
	 */
	private static final String MATCHES = """
			SELECT rh.vote_id                  AS vote_id,
			       v.voted_at                  AS voted_at,
			       rh.outcome                  AS outcome,
			       rh.rating_before_milli      AS my_before,
			       rh.rating_after_milli       AS my_after,
			       opp.id                      AS opp_artwork_id,
			       opp.hidden                  AS opp_hidden,
			       COALESCE(opp.image_thumb_object_key, opp.image_object_key) AS opp_object_key,
			       u.handle                    AS opp_handle,
			       u.nickname                  AS opp_nickname,
			       orh.rating_before_milli     AS opp_before
			  FROM rating_history rh
			  JOIN votes v ON v.id = rh.vote_id
			  JOIN rating_history orh
			    ON orh.vote_id = rh.vote_id AND orh.artwork_id <> rh.artwork_id
			  JOIN artworks opp ON opp.id = orh.artwork_id
			  JOIN user_profiles u ON u.user_id = opp.creator_id
			 WHERE rh.artwork_id = :artworkId
			 ORDER BY rh.processing_sequence
			""";

	/** 해시태그만. 스타일은 투표가 같은 스타일 안에서만 이뤄져서 늘 리프트 1.0 이다 */
	private static final String HASHTAGS = """
			SELECT at.artwork_id AS artwork_id, t.display_name AS name
			  FROM artwork_tags at
			  JOIN tags t ON t.id = at.tag_id
			 WHERE at.artwork_id IN (:artworkIds)
			   AND t.category = 'HASHTAG'
			""";

	private final JdbcClient jdbcClient;

	JdbcWorkReportQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public Optional<Head> head(long artworkId, long ownerId) {
		return jdbcClient.sql(HEAD)
				.param("artworkId", artworkId)
				.param("ownerId", ownerId)
				.query((resultSet, rowNumber) -> new Head(
						resultSet.getLong("artwork_id"),
						resultSet.getString("object_key"),
						resultSet.getLong("style_tag_id"),
						resultSet.getLong("rating_milli"),
						resultSet.getLong("wins"),
						resultSet.getLong("losses"),
						resultSet.getLong("match_count")))
				.optional();
	}

	@Override
	public List<Match> matches(long artworkId) {
		return jdbcClient.sql(MATCHES)
				.param("artworkId", artworkId)
				.query((resultSet, rowNumber) -> new Match(
						resultSet.getLong("vote_id"),
						resultSet.getObject("voted_at", OffsetDateTime.class).toInstant(),
						"WIN".equals(resultSet.getString("outcome")),
						resultSet.getLong("my_before"),
						resultSet.getLong("my_after"),
						resultSet.getLong("opp_artwork_id"),
						resultSet.getString("opp_object_key"),
						resultSet.getBoolean("opp_hidden"),
						resultSet.getString("opp_handle"),
						resultSet.getString("opp_nickname"),
						resultSet.getLong("opp_before")))
				.list();
	}

	@Override
	public List<Hashtag> hashtagsOf(List<Long> artworkIds) {
		if (artworkIds.isEmpty()) {
			return List.of();
		}
		return jdbcClient.sql(HASHTAGS)
				.param("artworkIds", artworkIds)
				.query((resultSet, rowNumber) -> new Hashtag(
						resultSet.getLong("artwork_id"),
						resultSet.getString("name")))
				.list();
	}
}
