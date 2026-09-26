package com.ssafy.aicc.evaluation.report;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ReportFragments.ReportMatch;
import com.ssafy.aicc.common.composition.ReportFragments.ReportRating;

/**
 * 작품 성적 리포트의 Evaluation 몫(결정 #37 §6) — 레이팅과 경기 전부. 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 *
 * <p><b>레이팅은 {@code rating_history} 에서 읽는다.</b> 「나보다 200 낮은 상대에게 졌다」는 <b>그때</b> 200이 낮았다는 뜻이다.
 * 한 투표에 두 줄(내 것·상대 것)이 있어서 같은 {@code vote_id} 의 다른 작품 줄을 붙이면 상대와 그때의 레이팅이 함께 나온다.
 * 순서는 {@code processing_sequence} 다 — 같은 초에 여러 판이 처리되면 시각으로는 순서가 갈리지 않는다.
 */
@Component
public class EvaluationReportQuery {

	private final JdbcClient jdbc;

	EvaluationReportQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public ReportRating find(long artworkId) {
		long[] head = jdbc.sql("""
						SELECT COALESCE(max(rating_milli), 0) AS rating_milli, COALESCE(max(wins), 0) AS wins,
						       COALESCE(max(losses), 0) AS losses, COALESCE(max(comparison_count), 0) AS match_count
						  FROM artwork_ratings WHERE artwork_id = :artworkId
						""")
				.param("artworkId", artworkId)
				.query((rs, row) -> new long[] {rs.getLong("rating_milli"), rs.getLong("wins"), rs.getLong("losses"),
						rs.getLong("match_count")})
				.single();
		List<ReportMatch> matches = jdbc.sql("""
						SELECT rh.vote_id, v.voted_at, rh.outcome, rh.rating_before_milli AS my_before,
						       rh.rating_after_milli AS my_after, orh.artwork_id AS opp_artwork_id,
						       orh.rating_before_milli AS opp_before
						  FROM rating_history rh
						  JOIN votes v ON v.id = rh.vote_id
						  JOIN rating_history orh ON orh.vote_id = rh.vote_id AND orh.artwork_id <> rh.artwork_id
						 WHERE rh.artwork_id = :artworkId
						 ORDER BY rh.processing_sequence
						""")
				.param("artworkId", artworkId)
				.query((rs, row) -> new ReportMatch(rs.getLong("vote_id"), rs.getObject("voted_at", OffsetDateTime.class),
						"WIN".equals(rs.getString("outcome")), rs.getLong("my_before"), rs.getLong("my_after"),
						rs.getLong("opp_artwork_id"), rs.getLong("opp_before")))
				.list();
		return new ReportRating(head[0], head[1], head[2], head[3], matches);
	}
}
