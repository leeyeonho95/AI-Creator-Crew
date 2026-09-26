package com.ssafy.aicc.evaluation.mentor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.MentorFragments.CreatorDetail;
import com.ssafy.aicc.common.composition.MentorFragments.Standing;
import com.ssafy.aicc.common.composition.MentorFragments.Work;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.evaluation.rating.RatingTier;

/**
 * 멘토 찾기·멘토 프로필의 Evaluation 몫(6단계 정책 2). Mentoring 이 사람·설정·응답 지표를 갖고, 성적·대표작·「내가 뽑은 횟수」는
 * 여기서 받는다. 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 *
 * <p><b>창작자 랭킹·프로필과 같은 규칙·같은 읽기 모델이다</b>({@code EvaluationProfileQuery}) — ① 20경기 이상인 작품만 자격 ② 숨긴
 * 작품도 점수에 넣고 내린 작품은 뺀다 ③ 한 화풍에 상위 3작이 안 되면 그 화풍에는 점수가 없다. 대표작은 공개 작품만, 자격이 있는
 * 화풍에서만 고른다 — 화면이 「가르치는 스타일에서만 고릅니다」라고 적는다.
 */
@Component
public class MentorDirectoryQuery {

	private static final int MIN_MATCHES = RatingDisclosure.RANK_ELIGIBLE_FROM;
	private static final int TOP_WORKS = 3;

	/** 활동 중이고 지워지지 않은 작품. 숨김은 보지 않는다 */
	private static final String LIVE = "a.status = 'ACTIVE' AND a.deleted = false AND a.primary_style_id IS NOT NULL";

	/** 한 화풍에 자격 작품이 3개 이상인 창작자. 화풍을 주면 그 화풍만 본다 */
	private static final String QUALIFIED = """
			SELECT DISTINCT a.creator_id
			  FROM artwork_ratings r
			  JOIN candidate_artworks a ON a.artwork_id = r.artwork_id AND %s
			 WHERE r.comparison_count >= :minMatches
			   AND (CAST(:styleTagId AS bigint) IS NULL OR a.primary_style_id = CAST(:styleTagId AS bigint))
			 GROUP BY a.creator_id, a.primary_style_id
			HAVING count(*) >= :topWorks
			 ORDER BY a.creator_id
			""".formatted(LIVE);

	private static final String STANDINGS = """
			WITH eligible AS (
			    SELECT a.primary_style_id AS style_id,
			           a.creator_id,
			           r.rating_milli,
			           ROW_NUMBER() OVER (
			               PARTITION BY a.creator_id, a.primary_style_id
			               ORDER BY r.rating_milli DESC, r.artwork_id ASC
			           ) AS rating_rank
			      FROM artwork_ratings r
			      JOIN candidate_artworks a ON a.artwork_id = r.artwork_id AND %s
			     WHERE r.comparison_count >= :minMatches
			       AND a.creator_id IN (:creatorIds)
			)
			SELECT creator_id,
			       style_id,
			       CAST(SUM(rating_milli) AS bigint) / CAST(:topWorks AS bigint) AS score_milli,
			       COUNT(*) AS works
			  FROM eligible
			 WHERE rating_rank <= :topWorks
			 GROUP BY creator_id, style_id
			HAVING COUNT(*) = :topWorks
			 ORDER BY score_milli DESC, style_id ASC
			""".formatted(LIVE);

	/** 대표작. 공개 작품만, 자격이 있는 화풍에서만, 레이팅 높은 순 */
	private static final String TOP_WORKS_SQL = """
			SELECT creator_id, artwork_id, title, object_key, style_id, rating_milli
			  FROM (
			    SELECT a.creator_id                         AS creator_id,
			           a.artwork_id                         AS artwork_id,
			           a.title                              AS title,
			           COALESCE(a.thumb_object_key, a.image_object_key) AS object_key,
			           a.primary_style_id                   AS style_id,
			           COALESCE(rating.rating_milli, 0)     AS rating_milli,
			           ROW_NUMBER() OVER (
			               PARTITION BY a.creator_id
			               ORDER BY COALESCE(rating.rating_milli, 0) DESC, a.artwork_id ASC
			           ) AS seat
			      FROM candidate_artworks a
			      LEFT JOIN artwork_ratings rating ON rating.artwork_id = a.artwork_id
			     WHERE a.creator_id IN (:creatorIds)
			       AND %1$s
			       AND a.hidden = false
			       AND EXISTS (
			         SELECT 1
			           FROM artwork_ratings r
			           JOIN candidate_artworks q ON q.artwork_id = r.artwork_id
			            AND q.status = 'ACTIVE' AND q.deleted = false
			          WHERE q.creator_id = a.creator_id
			            AND q.primary_style_id = a.primary_style_id
			            AND r.comparison_count >= :minMatches
			         HAVING count(*) >= :topWorks)
			  ) ranked
			 WHERE seat <= :perCreator
			 ORDER BY creator_id, seat
			""".formatted(LIVE);

	/**
	 * 보는 사람이 투표에서 그 창작자의 작품을 고른 횟수. 추천 근거다. 화풍을 주면 그 화풍에서 고른 횟수만 센다 — 어느 칩을 눌러도
	 * 추천이 그대로이던 문제를 막는다.
	 */
	private static final String PICKED = """
			SELECT picked.creator_id AS creator_id, count(*) AS picked
			  FROM votes v
			  JOIN candidate_artworks picked ON picked.artwork_id = v.selected_artwork_id
			 WHERE v.voter_id = :viewerId
			   AND picked.creator_id IN (:creatorIds)
			   AND (CAST(:styleTagId AS bigint) IS NULL OR picked.primary_style_id = CAST(:styleTagId AS bigint))
			 GROUP BY picked.creator_id
			""";

	private final JdbcClient jdbc;
	private final MentorBadgeCounter badges;

	MentorDirectoryQuery(JdbcClient jdbc, MentorBadgeCounter badges) {
		this.jdbc = jdbc;
		this.badges = badges;
	}

	/** 성적으로 멘토 자격이 있는 창작자. 수동 부여({@code is_mentor})·멘토 끄기는 Mentoring 이 본다 */
	public List<Long> qualifiedCreators(Long styleTagId) {
		return jdbc.sql(QUALIFIED)
				.param("styleTagId", styleTagId)
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query(Long.class)
				.list();
	}

	/**
	 * 창작자마다 성적·대표작·「내가 뽑은 횟수」. 질의는 셋(배지를 달면 화풍마다 더)이다 — 창작자마다 돌리면 목록 한 장에 수백 번이다.
	 *
	 * @param styleTagId 「내가 뽑은 횟수」를 그 화풍으로 좁힌다. null 이면 전부
	 * @param withBadges 배지 수를 센다. 한 화풍에 월별 랭킹을 12번 읽으므로 프로필 한 사람에만 쓴다
	 * @return 물은 순서대로. 성적이 없는 창작자도 빈 목록으로 싣는다
	 */
	public List<CreatorDetail> details(
			Collection<Long> creatorIds, long viewerId, Long styleTagId, int perCreator, boolean withBadges) {
		if (creatorIds.isEmpty()) {
			return List.of();
		}
		Map<Long, List<Standing>> standings = new LinkedHashMap<>();
		Map<Long, List<Work>> works = new LinkedHashMap<>();
		Map<Long, Long> picked = new LinkedHashMap<>();
		record Scored(long creatorId, String styleId, long score, long works) {
		}
		List<Scored> scored = jdbc.sql(STANDINGS)
				.param("creatorIds", creatorIds)
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query((rs, row) -> new Scored(rs.getLong("creator_id"), String.valueOf(rs.getLong("style_id")),
						rs.getLong("score_milli"), rs.getLong("works")))
				.list();
		// 배지는 월별 랭킹을 다시 읽는다. 결과 집합을 다 닫은 뒤에 센다
		for (Scored row : scored) {
			Long badgeCount = withBadges ? badges.count(row.creatorId(), row.styleId()) : null;
			standings.computeIfAbsent(row.creatorId(), id -> new ArrayList<>()).add(new Standing(
					row.styleId(), row.score(), row.works(), RatingTier.ofMilli(row.score()).name(), badgeCount));
		}
		if (perCreator > 0) {
			jdbc.sql(TOP_WORKS_SQL)
					.param("creatorIds", creatorIds)
					.param("perCreator", perCreator)
					.param("minMatches", MIN_MATCHES)
					.param("topWorks", TOP_WORKS)
					.query((rs, row) -> works.computeIfAbsent(rs.getLong("creator_id"), id -> new ArrayList<>())
							.add(new Work(rs.getLong("artwork_id"), rs.getString("title"), rs.getString("object_key"),
									String.valueOf(rs.getLong("style_id")), rs.getLong("rating_milli"))))
					.list();
		}
		jdbc.sql(PICKED)
				.param("viewerId", viewerId)
				.param("creatorIds", creatorIds)
				.param("styleTagId", styleTagId)
				.query((rs, row) -> picked.put(rs.getLong("creator_id"), rs.getLong("picked")))
				.list();
		return creatorIds.stream().distinct()
				.map(id -> new CreatorDetail(id, picked.getOrDefault(id, 0L),
						standings.getOrDefault(id, List.of()), works.getOrDefault(id, List.of())))
				.toList();
	}
}
