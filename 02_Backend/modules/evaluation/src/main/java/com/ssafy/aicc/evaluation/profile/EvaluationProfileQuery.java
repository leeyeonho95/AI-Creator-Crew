package com.ssafy.aicc.evaluation.profile;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ProfileFragments.EvaluationProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.RatedWork;
import com.ssafy.aicc.common.composition.ProfileFragments.Standing;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;

/**
 * 프로필의 Evaluation 몫(결정 #37 §5). 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 *
 * <p><b>창작자 랭킹({@code JdbcCreatorRankingSource})과 같은 규칙·같은 읽기 모델이다</b> — 프로필에 적힌 순위와 랭킹 화면의
 * 순위가 다르면 둘 중 하나는 거짓말이 된다. ① 20경기 이상인 작품만 자격 ② 숨긴 작품도 점수에 넣고 내린 작품은 뺀다
 * ③ 상위 3작이 안 되면 그 화풍에는 점수가 없다. 작품의 상태·화풍은 후보 작품 읽기 모델({@code candidate_artworks})로 본다.
 */
@Component
public class EvaluationProfileQuery {

	private static final int MIN_MATCHES = RatingDisclosure.RANK_ELIGIBLE_FROM;
	private static final int TOP_WORKS = 3;

	/** 활동 중이고 지워지지 않은 작품. 숨김은 보지 않는다 */
	private static final String LIVE = "a.status = 'ACTIVE' AND a.deleted = false";

	/** 순위는 전체 창작자를 세야 나오므로 윈도우 함수로 같이 뽑고 마지막에 내 행만 남긴다 */
	private static final String STANDINGS = """
			WITH eligible AS (
			    SELECT a.primary_style_id AS style_id,
			           a.creator_id,
			           r.rating_milli,
			           ROW_NUMBER() OVER (
			               PARTITION BY a.primary_style_id, a.creator_id
			               ORDER BY r.rating_milli DESC, r.artwork_id ASC
			           ) AS rating_rank
			      FROM artwork_ratings r
			      JOIN candidate_artworks a
			        ON a.artwork_id = r.artwork_id AND %1$s AND a.primary_style_id IS NOT NULL
			     WHERE r.comparison_count >= :minMatches
			),
			scored AS (
			    SELECT style_id, creator_id,
			           CAST(SUM(rating_milli) AS bigint) / CAST(:topWorks AS bigint) AS score_milli
			      FROM eligible
			     WHERE rating_rank <= :topWorks
			     GROUP BY style_id, creator_id
			    HAVING COUNT(*) = :topWorks
			),
			ranked AS (
			    SELECT scored.*,
			           ROW_NUMBER() OVER (PARTITION BY style_id ORDER BY score_milli DESC, creator_id ASC) AS rank,
			           COUNT(*) OVER (PARTITION BY style_id) AS total
			      FROM scored
			)
			SELECT ranked.style_id, ranked.score_milli, ranked.rank, ranked.total,
			       (SELECT count(*) FROM candidate_artworks a
			         WHERE a.creator_id = ranked.creator_id AND %1$s AND a.primary_style_id = ranked.style_id) AS works
			  FROM ranked
			 WHERE ranked.creator_id = :userId
			 ORDER BY ranked.score_milli DESC, ranked.style_id ASC
			""".formatted(LIVE);

	/** 공개 작품만 — 숨긴 작품의 썸네일을 남에게 내보내면 안 된다. 창작자 랭킹의 대표작 규칙과 같다 */
	private static final String BEST = """
			SELECT r.artwork_id, r.rating_milli
			  FROM artwork_ratings r
			  JOIN candidate_artworks a
			    ON a.artwork_id = r.artwork_id AND %s AND a.hidden = false AND a.primary_style_id IS NOT NULL
			 WHERE a.creator_id = :userId
			 ORDER BY r.rating_milli DESC, r.artwork_id ASC
			 LIMIT :limit
			""".formatted(LIVE);

	private final JdbcClient jdbc;

	EvaluationProfileQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 멘토 자격만 가볍게 본다 — 자기 작품만 보는 EXISTS 한 번이다(전체 순위 계산을 돌리지 않는다). 조건은
	 * {@link EvaluationProfile#qualifiedByRecord()} 와 같다: 한 화풍에 20경기 이상 작품이 3개 이상.
	 */
	public boolean qualifiedByRecord(long userId) {
		return Boolean.TRUE.equals(jdbc.sql("""
						SELECT EXISTS (
						    SELECT 1
						      FROM artwork_ratings r
						      JOIN candidate_artworks a ON a.artwork_id = r.artwork_id AND %s AND a.primary_style_id IS NOT NULL
						     WHERE a.creator_id = :userId AND r.comparison_count >= :minMatches
						     GROUP BY a.primary_style_id
						    HAVING count(*) >= :topWorks)
						""".formatted(LIVE))
				.param("userId", userId).param("minMatches", MIN_MATCHES).param("topWorks", TOP_WORKS)
				.query(Boolean.class).single());
	}

	/** @param best 대표작 후보 수. 0 이면 싣지 않는다 */
	public EvaluationProfile find(long userId, int best) {
		long comparedPairs = jdbc.sql("SELECT count(*) FROM votes WHERE voter_id = :userId")
				.param("userId", userId).query(Long.class).single();
		// 숨긴 작품도 센다 — 실제로 치른 경기이고, 내려놨다고 없던 일이 되지 않는다
		long totalMatches = jdbc.sql("SELECT coalesce(sum(r.comparison_count), 0) FROM artwork_ratings r"
						+ " JOIN candidate_artworks a ON a.artwork_id = r.artwork_id AND " + LIVE
						+ " WHERE a.creator_id = :userId")
				.param("userId", userId).query(Long.class).single();
		List<Standing> standings = jdbc.sql(STANDINGS)
				.param("userId", userId).param("minMatches", MIN_MATCHES).param("topWorks", TOP_WORKS)
				.query((rs, row) -> new Standing(rs.getLong("style_id"), rs.getLong("score_milli"), rs.getLong("rank"),
						rs.getLong("total"), rs.getLong("works")))
				.list();
		List<RatedWork> rated = best <= 0 ? List.of() : jdbc.sql(BEST)
				.param("userId", userId).param("limit", best)
				.query((rs, row) -> new RatedWork(rs.getLong("artwork_id"), rs.getLong("rating_milli")))
				.list();
		// 멘토 자격: 한 화풍에 자격 작품이 3개 이상 — 점수가 있는 화풍이 하나라도 있다는 것과 같다
		return new EvaluationProfile(comparedPairs, totalMatches, standings, rated, !standings.isEmpty());
	}
}
