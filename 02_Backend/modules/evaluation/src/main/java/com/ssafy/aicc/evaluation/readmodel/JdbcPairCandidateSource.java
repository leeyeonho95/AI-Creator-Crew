package com.ssafy.aicc.evaluation.readmodel;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.StyleCatalog;
import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;

/**
 * {@link PairCandidateSource}의 실제 구현. gallery의 공개 조건(`ACTIVE AND hidden = false`)과 대표 스타일을
 * 그대로 쓰고, 아직 경기가 없는 작품은 계산기의 초기 Rating과 경기 0회로 본다.
 *
 * <p>작품은 Evaluation 후보 읽기 모델({@code candidate_artworks}, V43)에서 읽는다 — artwork 표를 JOIN 하지 않는다
 * (MSA 4단계). 활성 화풍은 {@link StyleCatalog} 로 거른다.
 *
 * <p>본인 작품 제외와 세션 내 중복 제외는 여기서 하지 않는다. {@code PairDrawer}가 맡는다.
 */
@Component
public class JdbcPairCandidateSource implements PairCandidateSource {

	private static final String SQL = """
			SELECT a.artwork_id AS id,
			       a.creator_id,
			       a.created_at,
			       COALESCE(r.rating_milli, :initialRating) AS rating_milli,
			       COALESCE(r.comparison_count, 0)          AS match_count
			FROM candidate_artworks a
			LEFT JOIN artwork_ratings r ON r.artwork_id = a.artwork_id
			WHERE a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND a.deleted = false
			  AND a.primary_style_id = :styleTagId
			ORDER BY a.artwork_id
			""";

	private static final String COUNT_SQL = """
			SELECT a.primary_style_id AS style_tag_id, COUNT(*) AS candidates
			FROM candidate_artworks a
			WHERE a.status = 'ACTIVE'
			  AND a.hidden = false
			  AND a.deleted = false
			  AND a.primary_style_id IS NOT NULL
			  AND a.creator_id <> :excludedCreatorId
			GROUP BY a.primary_style_id
			""";

	private final JdbcClient jdbcClient;
	private final long initialRatingMilli;
	/** 활성 화풍만 센다. 화풍 목록은 Artwork 소유라 이 포트로 읽는다 */
	private final StyleCatalog styleCatalog;

	public JdbcPairCandidateSource(JdbcClient jdbcClient, RatingCalculator ratingCalculator,
			StyleCatalog styleCatalog) {
		this.jdbcClient = jdbcClient;
		this.initialRatingMilli = ratingCalculator.initialRatingMilli();
		this.styleCatalog = styleCatalog;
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
		java.util.Set<Long> active = new java.util.HashSet<>();
		styleCatalog.activeStyles().forEach(style -> active.add(style.tagId()));
		Map<Long, Integer> counts = new HashMap<>(rows.size());
		for (StyleCount row : rows) {
			if (active.contains(row.styleTagId())) {
				counts.put(row.styleTagId(), row.candidates());
			}
		}
		return counts;
	}

	private record StyleCount(long styleTagId, int candidates) {
	}
}
