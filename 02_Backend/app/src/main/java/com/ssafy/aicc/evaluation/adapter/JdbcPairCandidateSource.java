package com.ssafy.aicc.evaluation.adapter;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;

/**
 * {@link PairCandidateSource}의 실제 구현. gallery의 공개 조건(`ACTIVE AND hidden = false`)과 대표 스타일 join을
 * 그대로 쓰고, 아직 경기가 없는 작품은 계산기의 초기 Rating과 경기 0회로 본다.
 *
 * <p>본인 작품 제외와 세션 내 중복 제외는 여기서 하지 않는다. {@code PairDrawer}가 맡는다.
 */
@Component
public class JdbcPairCandidateSource implements PairCandidateSource {

	private static final String SQL = """
			SELECT a.id,
			       a.creator_id,
			       a.created_at,
			       COALESCE(r.rating_milli, :initialRating) AS rating_milli,
			       COALESCE(r.comparison_count, 0)          AS match_count
			FROM artworks a
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			LEFT JOIN artwork_ratings r ON r.artwork_id = a.id
			WHERE a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND primary_style.tag_id = :styleTagId
			ORDER BY a.id
			""";

	private static final String COUNT_SQL = """
			SELECT primary_style.tag_id AS style_tag_id, COUNT(*) AS candidates
			FROM artworks a
			JOIN artwork_tags primary_style
			  ON primary_style.artwork_id = a.id
			 AND primary_style.primary_style = true
			JOIN tags t ON t.id = primary_style.tag_id AND t.category = 'STYLE' AND t.active = true
			WHERE a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND a.creator_id <> :excludedCreatorId
			GROUP BY primary_style.tag_id
			""";

	private final JdbcClient jdbcClient;
	private final long initialRatingMilli;

	public JdbcPairCandidateSource(JdbcClient jdbcClient, RatingCalculator ratingCalculator) {
		this.jdbcClient = jdbcClient;
		this.initialRatingMilli = ratingCalculator.initialRatingMilli();
	}

	@Override
	public List<PairCandidate> candidates(long styleTagId) {
		return jdbcClient.sql(SQL)
				.param("styleTagId", styleTagId)
				.param("initialRating", initialRatingMilli)
				.query((rs, rowNum) -> new PairCandidate(
						rs.getLong("id"),
						rs.getLong("creator_id"),
						rs.getLong("rating_milli"),
						rs.getLong("match_count"),
						rs.getObject("created_at", OffsetDateTime.class).toInstant()
				))
				.list();
	}

	@Override
	public Map<Long, Integer> candidateCounts(long excludedCreatorId) {
		List<StyleCount> rows = jdbcClient.sql(COUNT_SQL)
				.param("excludedCreatorId", excludedCreatorId)
				.query((rs, rowNum) -> new StyleCount(rs.getLong("style_tag_id"), rs.getInt("candidates")))
				.list();
		Map<Long, Integer> counts = new HashMap<>(rows.size());
		for (StyleCount row : rows) {
			counts.put(row.styleTagId(), row.candidates());
		}
		return counts;
	}

	private record StyleCount(long styleTagId, int candidates) {
	}
}
