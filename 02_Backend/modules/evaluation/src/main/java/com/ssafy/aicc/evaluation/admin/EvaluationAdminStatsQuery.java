package com.ssafy.aicc.evaluation.admin;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStats;

/**
 * 관리자 조회의 Evaluation 몫(결정 #37 §3). 투표·레이팅이 Evaluation 소유라 여기서 센다. 내부 API 와 같은 프로세스 조립(app
 * 단독)이 같이 쓴다.
 */
@Component
public class EvaluationAdminStatsQuery {

	/**
	 * 사람마다 투표 수와 골드 스탠다드 통과.
	 *
	 * <p><b>통과 판정은 근사치다.</b> 골드 쌍은 레이팅 차 400 이상으로 뽑지만 그때 어느 쪽이 높았는지를 {@code votes} 에 남기지
	 * 않는다. 그래서 <b>현재</b> 레이팅으로 비교한다. 레이팅 행이 없는 작품이 섞인 쌍은 분모에서도 뺀다 — 판정이 없는 것을 오답으로
	 * 세지 않는다.
	 */
	private static final String VOTERS = """
			SELECT vote.voter_id,
			       count(*) AS total_votes,
			       count(*) FILTER (WHERE vote.gold_standard AND vote.result = 'SELECTED'
			                        AND rating_a.rating_milli IS NOT NULL AND rating_b.rating_milli IS NOT NULL) AS gold_total,
			       count(*) FILTER (WHERE vote.gold_standard AND vote.result = 'SELECTED'
			                        AND rating_a.rating_milli IS NOT NULL AND rating_b.rating_milli IS NOT NULL
			                        AND vote.selected_artwork_id = CASE WHEN rating_a.rating_milli >= rating_b.rating_milli
			                                                            THEN vote.artwork_a_id ELSE vote.artwork_b_id END)
			           AS gold_passed,
			       avg(vote.response_time_ms) FILTER (WHERE vote.result = 'SELECTED') AS avg_response_ms
			  FROM votes vote
			  LEFT JOIN artwork_ratings rating_a ON rating_a.artwork_id = vote.artwork_a_id
			  LEFT JOIN artwork_ratings rating_b ON rating_b.artwork_id = vote.artwork_b_id
			 WHERE vote.voter_id IN (:ids)
			 GROUP BY vote.voter_id
			""";

	/**
	 * 화풍마다 매치 수와 평균 레이팅. 평균은 이 서비스가 순위에 쓰는 화풍(후보 작품 읽기 모델의 {@code primary_style_id})으로
	 * 묶는다 — 확정 화풍 태그가 아직 없는 작품은 빠진다.
	 */
	private static final String STYLES = """
			SELECT style.style_id,
			       (SELECT count(*) FROM votes vote WHERE vote.style_tag_id = style.style_id) AS matches,
			       (SELECT avg(rating.rating_milli) FROM candidate_artworks candidate
			          JOIN artwork_ratings rating ON rating.artwork_id = candidate.artwork_id
			         WHERE candidate.primary_style_id = style.style_id) AS avg_rating_milli
			  FROM (SELECT DISTINCT style_tag_id AS style_id FROM votes WHERE style_tag_id IS NOT NULL
			        UNION SELECT DISTINCT primary_style_id FROM candidate_artworks WHERE primary_style_id IS NOT NULL) style
			""";

	private final JdbcClient jdbc;

	EvaluationAdminStatsQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 투표가 없는 사람은 결과에 없다 */
	public List<VoterStats> voters(Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return List.of();
		}
		return jdbc.sql(VOTERS).param("ids", userIds)
				.query((rs, row) -> {
					BigDecimal avg = rs.getBigDecimal("avg_response_ms");
					return new VoterStats(rs.getLong("voter_id"), rs.getLong("total_votes"), rs.getLong("gold_total"),
							rs.getLong("gold_passed"), avg == null ? null : avg.doubleValue());
				})
				.list();
	}

	public long sessionsSince(Instant since) {
		return jdbc.sql("SELECT count(*) FROM play_sessions WHERE created_at >= :since")
				.param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
				.query(Long.class).single();
	}

	/** @param styleId null 이면 기록이 있는 모든 화풍 */
	public List<EvaluationStyleStat> styles(Long styleId) {
		String sql = styleId == null ? STYLES : STYLES + " WHERE style.style_id = :styleId";
		JdbcClient.StatementSpec spec = jdbc.sql(sql);
		if (styleId != null) {
			spec = spec.param("styleId", styleId);
		}
		return spec.query((rs, row) -> {
			BigDecimal avg = rs.getBigDecimal("avg_rating_milli");
			return new EvaluationStyleStat(rs.getLong("style_id"), rs.getLong("matches"),
					avg == null ? null : avg.doubleValue());
		}).list();
	}
}
