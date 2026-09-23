package com.ssafy.aicc.identity.adapter;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.identity.service.MyProfileQuery;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;

/**
 * 프로필 화면이 쓰는 세 질의.
 *
 * <p>JPA 를 쓰지 않는다. 한 화면이 `users`·`votes`·`artworks`·`artwork_ratings` 를 함께 읽는데,
 * 엔티티로 모으면 질의가 여러 번 나가고 모듈 사이에 의존이 생긴다.
 */
@Component
class JdbcMyProfileQuery implements MyProfileQuery {

	/**
	 * 가입일 · 누적 비교 쌍 · 작품 수를 한 번에 센다.
	 *
	 * <p>스칼라 서브쿼리를 쓴다. JOIN 으로 묶으면 투표 26건 × 작품 12건이 곱해져
	 * <b>같은 행을 여러 번 세게 된다.</b>
	 */
	private static final String ACTIVITY = """
			SELECT app_user.created_at AS joined_at,
			       (SELECT count(*) FROM votes WHERE votes.voter_id = app_user.id) AS compared_pairs,
			       (SELECT count(*) FROM artworks
			         WHERE artworks.creator_id = app_user.id
			           AND artworks.status = 'ACTIVE')                              AS works,
			       -- **요청과 답변을 나눠 센다** (2026-09-23 피드백). 한 숫자로 합치면
			       -- 「내가 물어본 것」인지 「내가 답해준 것」인지 화면이 말을 못 한다.
			       -- 전에는 `mentoring_threads` 가 없다는 이유로 0 이 박혀 있었다(V22 이후 생겼다)
			       (SELECT count(*) FROM mentoring_threads t
			         WHERE t.asker_id = app_user.id)                                AS mentorings_asked,
			       -- 답변은 **실제로 답한 것만** 센다. 받아만 두고 안 한 것은 실적이 아니다
			       (SELECT count(*) FROM mentoring_threads t
			         WHERE t.mentor_id = app_user.id
			           AND t.status = 'ANSWERED')                                   AS mentorings_answered
			  FROM users app_user
			 WHERE app_user.id = :userId
			""";

	/**
	 * 최근 올린 작품. <b>숨긴 것은 뺀다</b> — 내 화면이지만 썸네일 주소가 그대로 링크가 되고,
	 * 숨김은 「지금은 안 보이게 해 달라」는 뜻이다.
	 */
	private static final String RECENT_WORKS = """
			SELECT artwork.id                AS artwork_id,
			       artwork.title,
			       COALESCE(artwork.image_thumb_object_key, artwork.image_object_key) AS object_key,
			       primary_style.tag_id      AS style_id
			  FROM artworks artwork
			  JOIN artwork_tags primary_style
			    ON primary_style.artwork_id = artwork.id
			   AND primary_style.primary_style = true
			 WHERE artwork.creator_id = :userId
			   AND artwork.status = 'ACTIVE'
			   AND artwork.hidden = false
			 ORDER BY artwork.created_at DESC, artwork.id DESC
			 LIMIT :limit
			""";

	/**
	 * 스타일별 내 성적. <b>창작자 랭킹(RTG-05)과 같은 규칙이어야 한다</b> —
	 * 프로필에 적힌 순위와 랭킹 화면의 순위가 다르면 둘 중 하나는 거짓말이 된다.
	 *
	 * <p>그래서 `JdbcCreatorRankingSource` 와 세 가지를 맞춘다.
	 *   ① 20경기 이상인 작품만 자격이 있다
	 *   ② <b>숨긴 작품·내려간 작품도 점수에 넣는다.</b> 성적 세탁을 막는다(체인 3-3)
	 *   ③ 상위 3작이 안 되면 그 스타일에는 아예 점수가 없다
	 *
	 * <p>순위는 전체 창작자를 세야 나오므로 윈도우 함수로 같이 뽑는다. 마지막에 내 행만 남긴다 —
	 * 먼저 걸러내면 내 앞에 몇 명이 있는지 알 수 없다.
	 */
	private static final String STANDINGS = """
			WITH eligible AS (
			    SELECT primary_style.tag_id AS style_id,
			           artwork.creator_id,
			           rating.rating_milli,
			           ROW_NUMBER() OVER (
			               PARTITION BY primary_style.tag_id, artwork.creator_id
			               ORDER BY rating.rating_milli DESC, rating.artwork_id ASC
			           ) AS rating_rank
			      FROM artwork_ratings rating
			      JOIN artworks artwork
			        ON artwork.id = rating.artwork_id
			       AND artwork.status = 'ACTIVE'
			      JOIN artwork_tags primary_style
			        ON primary_style.artwork_id = artwork.id
			       AND primary_style.primary_style = true
			     WHERE rating.comparison_count >= :minMatches
			),
			scored AS (
			    SELECT style_id,
			           creator_id,
			           CAST(SUM(rating_milli) AS bigint) / CAST(:topWorks AS bigint) AS score_milli
			      FROM eligible
			     WHERE rating_rank <= :topWorks
			     GROUP BY style_id, creator_id
			    HAVING COUNT(*) = :topWorks
			),
			ranked AS (
			    SELECT scored.*,
			           ROW_NUMBER() OVER (
			               PARTITION BY style_id ORDER BY score_milli DESC, creator_id ASC
			           ) AS rank,
			           COUNT(*) OVER (PARTITION BY style_id) AS total
			      FROM scored
			)
			SELECT ranked.style_id,
			       (SELECT style_tag.display_name FROM tags style_tag
			         WHERE style_tag.id = ranked.style_id) AS style_name,
			       ranked.score_milli,
			       ranked.rank,
			       ranked.total,
			       (SELECT count(*)
			          FROM artworks mine
			          JOIN artwork_tags mine_style
			            ON mine_style.artwork_id = mine.id
			           AND mine_style.primary_style = true
			         WHERE mine.creator_id = ranked.creator_id
			           AND mine.status = 'ACTIVE'
			           AND mine_style.tag_id = ranked.style_id) AS works
			  FROM ranked
			 WHERE ranked.creator_id = :userId
			 ORDER BY ranked.score_milli DESC, ranked.style_id ASC
			""";

	/** 사람 자체의 값. 활동 중인 계정만 본다 - 정지·탈퇴한 사람의 프로필을 내보내지 않는다. */
	private static final String CARD = """
			SELECT handle, nickname, profile_image, public_profile, is_mentor, created_at
			  FROM users
			 WHERE users.id = :userId
			   AND status = 'ACTIVE'
			""";

	/**
	 * 레이팅 높은 순. <b>공개 작품만</b> 고른다 - 숨긴 작품의 썸네일을 남에게 내보내면 안 된다.
	 * 창작자 랭킹이 대표 작품을 고르는 규칙과 같다(`JdbcCreatorRankingSource` top_public).
	 */
	private static final String BEST_WORKS = """
			SELECT artwork.id                AS artwork_id,
			       artwork.title,
			       COALESCE(artwork.image_thumb_object_key, artwork.image_object_key) AS object_key,
			       primary_style.tag_id      AS style_id,
			       rating.rating_milli       AS rating_milli
			  FROM artworks artwork
			  JOIN artwork_ratings rating
			    ON rating.artwork_id = artwork.id
			  JOIN artwork_tags primary_style
			    ON primary_style.artwork_id = artwork.id
			   AND primary_style.primary_style = true
			 WHERE artwork.creator_id = :userId
			   AND artwork.status = 'ACTIVE'
			   AND artwork.hidden = false
			 ORDER BY rating.rating_milli DESC, artwork.id ASC
			 LIMIT :limit
			""";

	/**
	 * 이 사람 작품들이 치른 경기 수. 숨긴 작품도 센다 - 실제로 치른 경기이고,
	 * 내려놨다고 없던 일이 되지 않는다. 창작자 점수도 같은 이유로 숨김을 본다.
	 */
	private static final String TOTAL_MATCHES = """
			SELECT coalesce(sum(rating.comparison_count), 0) AS matches
			  FROM artwork_ratings rating
			  JOIN artworks artwork
			    ON artwork.id = rating.artwork_id
			   AND artwork.status = 'ACTIVE'
			 WHERE artwork.creator_id = :userId
			""";

	/**
	 * 랭킹 자격. <b>숫자를 여기 적지 않는다.</b> `JdbcCreatorRankingSource` 도 같은 상수를 쓰며,
	 * 한쪽만 바뀌면 프로필의 순위와 랭킹 화면의 순위가 소리 없이 갈린다.
	 */
	private static final int MIN_MATCHES = RatingDisclosure.RANK_ELIGIBLE_FROM;
	private static final int TOP_WORKS = 3;

	private final JdbcClient jdbcClient;

	/** 멘토 가격은 Mentoring 소유다(V35). 표를 직접 읽지 않는다 */
	private final MentorSettingsStore mentorSettings;

	JdbcMyProfileQuery(JdbcClient jdbcClient, MentorSettingsStore mentorSettings) {
		this.jdbcClient = jdbcClient;
		this.mentorSettings = mentorSettings;
	}

	@Override
	public Activity activity(long userId) {
		return jdbcClient.sql(ACTIVITY)
				.param("userId", userId)
				.query((resultSet, rowNumber) -> new Activity(
						resultSet.getLong("compared_pairs"),
						resultSet.getLong("works"),
						resultSet.getLong("mentorings_asked"),
						resultSet.getLong("mentorings_answered"),
						resultSet.getObject("joined_at", OffsetDateTime.class).toInstant()))
				.optional()
				// 인증을 통과했으므로 행이 있어야 한다. 없으면 그 사이에 지워진 것이고,
				// 여기서 예외를 던지는 대신 빈 값을 주면 화면이 0 으로 그려 사실을 감춘다.
				.orElseThrow(() -> new IllegalStateException("사용자를 찾을 수 없습니다: " + userId));
	}

	@Override
	public List<RecentWork> recentWorks(long userId, int limit) {
		return jdbcClient.sql(RECENT_WORKS)
				.param("userId", userId)
				.param("limit", limit)
				.query((resultSet, rowNumber) -> new RecentWork(
						resultSet.getLong("artwork_id"),
						resultSet.getString("title"),
						resultSet.getString("object_key"),
						String.valueOf(resultSet.getLong("style_id"))))
				.list();
	}

	@Override
	public Card card(long userId) {
		Integer mentorPrice = mentorSettings.find(userId).price();
		return jdbcClient.sql(CARD)
				.param("userId", userId)
				.query((resultSet, rowNumber) -> new Card(
						resultSet.getString("handle"),
						resultSet.getString("nickname"),
						resultSet.getString("profile_image"),
						resultSet.getBoolean("public_profile"),
						resultSet.getBoolean("is_mentor"),
						mentorPrice,
						resultSet.getObject("created_at", OffsetDateTime.class).toInstant()))
				.optional()
				.orElse(null);
	}

	@Override
	public List<BestWork> bestWorks(long userId, int limit) {
		return jdbcClient.sql(BEST_WORKS)
				.param("userId", userId)
				.param("limit", limit)
				.query((resultSet, rowNumber) -> new BestWork(
						resultSet.getLong("artwork_id"),
						resultSet.getString("title"),
						resultSet.getString("object_key"),
						String.valueOf(resultSet.getLong("style_id")),
						resultSet.getLong("rating_milli")))
				.list();
	}

	@Override
	public long totalMatches(long userId) {
		return jdbcClient.sql(TOTAL_MATCHES)
				.param("userId", userId)
				.query(Long.class)
				.single();
	}

	@Override
	public List<Standing> standings(long userId) {
		return jdbcClient.sql(STANDINGS)
				.param("userId", userId)
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query((resultSet, rowNumber) -> new Standing(
						String.valueOf(resultSet.getLong("style_id")),
						resultSet.getString("style_name"),
						resultSet.getLong("score_milli"),
						resultSet.getLong("rank"),
						resultSet.getLong("total"),
						resultSet.getLong("works")))
				.list();
	}
}
