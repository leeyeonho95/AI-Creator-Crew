package com.ssafy.aicc.evaluation.adapter;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.game.GameRatingCandidate;
import com.ssafy.aicc.evaluation.game.GameRatingCandidateSource;

/**
 * 레이팅 게임 후보. gallery 의 공개 조건(`ACTIVE AND hidden = false`)을 그대로 쓴다.
 *
 * <p><b>레이팅 행이 있고 경기를 한 번은 치른 작품만 온다.</b> 아직 겨뤄 본 적 없는 작품은 전부
 * 출발점(1000)이라 둘을 놓고 「어느 쪽이 높나」를 물으면 답이 없다. {@code JdbcPairCandidateSource}
 * 가 경기 0회를 초기 Rating 으로 채워 주는 것과 다른 점이다 — 그쪽은 겨룰 상대를 고르는 자리고
 * 여기는 이미 난 결과를 묻는 자리다.
 */
@Component
public class JdbcGameRatingCandidateSource implements GameRatingCandidateSource {

	private static final String SQL = """
			SELECT a.id,
			       primary_style.tag_id AS style_tag_id,
			       r.rating_milli
			FROM artworks a
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			JOIN artwork_ratings r ON r.artwork_id = a.id
			WHERE a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND a.creator_id <> :excludedCreatorId
			  AND r.comparison_count > 0
			ORDER BY a.id
			""";

	private final JdbcClient jdbcClient;

	public JdbcGameRatingCandidateSource(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<GameRatingCandidate> candidates(long excludedCreatorId) {
		return jdbcClient.sql(SQL)
				.param("excludedCreatorId", excludedCreatorId)
				.query((rs, rowNum) -> new GameRatingCandidate(
						rs.getLong("id"),
						rs.getLong("style_tag_id"),
						rs.getLong("rating_milli")))
				.list();
	}
}
