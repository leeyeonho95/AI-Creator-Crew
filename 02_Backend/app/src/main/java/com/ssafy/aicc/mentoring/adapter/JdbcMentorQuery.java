package com.ssafy.aicc.mentoring.adapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.mentoring.service.MentorQuery;
import com.ssafy.aicc.mentoring.service.MentoringPolicy;

@Component
class JdbcMentorQuery implements MentorQuery {

	/** 멘토가 한도·단가를 안 정했을 때. <b>설정 화면과 같은 값을 써야 한다</b> — {@link MentoringPolicy} */
	private static final int DEFAULT_DAILY_LIMIT = MentoringPolicy.DEFAULT_DAILY_LIMIT;
	private static final int DEFAULT_PRICE = MentoringPolicy.DEFAULT_PRICE;

	/** 랭킹 자격. <b>숫자를 여기 적지 않는다</b> — 창작자 랭킹과 한쪽만 바뀌면 순위가 갈린다. */
	private static final int MIN_MATCHES = RatingDisclosure.RANK_ELIGIBLE_FROM;
	private static final int TOP_WORKS = 3;

	/**
	 * 멘토 카드의 뼈대.
	 *
	 * <p><b>「멘토로 등록한 사람」이 아니라 「자격이 있는 사람」을 뽑는다.</b> 자격을 판정해
	 * {@code is_mentor} 를 켜주는 코드가 어디에도 없어서, 그 칸을 조건으로 쓰면 목록이 늘
	 * 비어 있었다. 명세도 「신청하는 게 아니라 조건을 채우면 열린다」다.
	 *
	 * <p>끄는 것만 저장한다({@code mentor_opted_out}) — 「자격이 있어도 안 할 수 있다」.
	 *
	 * <p>{@code is_mentor} 는 <b>수동 부여</b>로 남긴다. 자격이 없어도 사람이 켜 둔 경우를
	 * 존중한다 — 지우면 과거에 켜 둔 뜻이 사라진다.
	 *
	 * <p>⚠ 자격 기준은 <b>명세보다 느슨하다.</b> 명세는 「최근 12시즌 중 배지 3개」인데
	 * 배지는 시즌이 봉인돼야 생긴다. 지금은 봉인된 시즌이 없어 그 규칙으로는 아무도 멘토가
	 * 못 된다. 그래서 창작자 랭킹과 같은 규칙(한 화풍에서 20경기 채운 작품 3장)을 쓴다.
	 *
	 * <p>응답 지표를 스칼라 서브쿼리로 뽑는다. JOIN 으로 묶으면 <b>투표 수 × 요청 수가
	 * 곱해져</b> 같은 행을 여러 번 센다({@code JdbcMyProfileQuery} 에서 겪은 것과 같다).
	 *
	 * <p>「내가 뽑은 횟수」는 보는 사람마다 다르다. 그래서 캐시가 안 되고 매번 센다 —
	 * {@code votes.selected_artwork_id} 로 그 창작자의 작품을 몇 번 골랐는지다.
	 *
	 * <p><b>{@code :styleTagId} 는 두 군데에 걸린다.</b> 화풍을 고르면 그 화풍에 자격이 있는
	 * 사람만 남고, 추천 근거도 <b>그 화풍에서 뽑은 횟수</b>로 바뀐다. 전에는 자격 조건만
	 * 걸었는데 그마저 「그 화풍 작품 1장」이라 사실상 아무도 안 걸러졌고, 추천은 화풍과
	 * 무관하게 세고 있었다 — <b>어느 칩을 눌러도 추천 세 사람이 그대로였다.</b>
	 *
	 * <p>null 이면 전부다. 그래서 {@code CAST(... AS bigint) IS NULL} 로 한 문장에 담는다 —
	 * SQL 을 두 벌로 나누면 한쪽만 고쳐진다.
	 */
	private static final String CARDS = """
			SELECT u.user_id                                  AS user_id,
			       u.handle                              AS handle,
			       u.nickname                            AS nickname,
			       u.profile_image                       AS profile_image,
			       u.wallet_address                      AS wallet_address,
			       COALESCE(ms.price, :defaultPrice)             AS price,
			       COALESCE(ms.daily_limit, :defaultLimit)       AS daily_limit,
			       (SELECT count(*) FROM mentoring_threads t
			         WHERE t.mentor_id = u.user_id AND t.asked_at >= :since)          AS today_count,
			       (SELECT count(*) FROM mentoring_threads t
			         WHERE t.mentor_id = u.user_id
			           AND t.status IN ('ACCEPTED', 'ANSWERED', 'DECLINED'))     AS responded_count,
			       (SELECT count(*) FROM mentoring_threads t
			         WHERE t.mentor_id = u.user_id AND t.status = 'EXPIRED')          AS ignored_count,
			       (SELECT count(*) FROM mentoring_threads t
			         WHERE t.mentor_id = u.user_id AND t.status = 'ANSWERED')         AS answered_count,
			       (SELECT avg(EXTRACT(EPOCH FROM (
			                  LEAST(COALESCE(t.responded_at, t.answered_at),
			                        COALESCE(t.answered_at, t.responded_at)) - t.asked_at)) / 3600.0)
			          FROM mentoring_threads t
			         WHERE t.mentor_id = u.user_id
			           AND (t.responded_at IS NOT NULL OR t.answered_at IS NOT NULL)) AS response_hours,
			       (SELECT count(*) FROM votes v
			          JOIN artworks picked ON picked.id = v.selected_artwork_id
			          LEFT JOIN artwork_tags pt
			            ON pt.artwork_id = picked.id AND pt.primary_style = true
			         WHERE v.voter_id = :viewerId AND picked.creator_id = u.user_id
			           AND (CAST(:styleTagId AS bigint) IS NULL
			                OR pt.tag_id = CAST(:styleTagId AS bigint)))  AS picked_by_me
			  -- 사람은 사용자 읽기 모델, 멘토 설정은 Mentoring 소유 표에서 읽는다(MSA 2b, V35)
			  FROM user_profiles u
			  LEFT JOIN mentor_settings ms ON ms.user_id = u.user_id
			 WHERE u.status = 'ACTIVE'
			   AND u.user_id <> :viewerId
			   AND COALESCE(ms.opted_out, false) = false
			   AND (u.is_mentor = true OR EXISTS (
			     SELECT 1
			       FROM artwork_ratings r
			       JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE'
			       JOIN artwork_tags s ON s.artwork_id = a.id AND s.primary_style = true
			      WHERE a.creator_id = u.user_id AND r.comparison_count >= :minMatches
			      GROUP BY s.tag_id
			     HAVING count(*) >= :topWorks))
			   AND (CAST(:styleTagId AS bigint) IS NULL OR EXISTS (
			     SELECT 1
			       FROM artwork_ratings r
			       JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE'
			       JOIN artwork_tags s ON s.artwork_id = a.id AND s.primary_style = true
			      WHERE a.creator_id = u.user_id
			        AND s.tag_id = CAST(:styleTagId AS bigint)
			        AND r.comparison_count >= :minMatches
			     HAVING count(*) >= :topWorks))
			""";

	/**
	 * 화풍별 성적. 창작자 랭킹(RTG-05)과 <b>같은 규칙</b>이다 — 다르면 프로필의 티어와
	 * 랭킹 화면의 티어가 갈린다.
	 */
	private static final String STANDINGS = """
			WITH eligible AS (
			    SELECT primary_style.tag_id AS style_id,
			           artwork.creator_id,
			           rating.rating_milli,
			           ROW_NUMBER() OVER (
			               PARTITION BY artwork.creator_id, primary_style.tag_id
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
			       AND artwork.creator_id IN (:mentorIds)
			)
			SELECT creator_id,
			       style_id,
			       CAST(SUM(rating_milli) AS bigint) / CAST(:topWorks AS bigint) AS score_milli,
			       COUNT(*) AS works
			  FROM eligible
			 WHERE rating_rank <= :topWorks
			 GROUP BY creator_id, style_id
			HAVING COUNT(*) = :topWorks
			 ORDER BY score_milli DESC
			""";

	/**
	 * 대표작. 숨긴 작품은 안 내보낸다 — 남에게 보이는 자리다.
	 *
	 * <p><b>자격이 있는 화풍의 작품만 고른다.</b> 화면이 「가르치는 스타일에서만 고릅니다」라고
	 * 적어 두고 실제로는 레이팅 높은 순으로 전부에서 골랐다 — 수채화 멘토의 대표작에 픽셀아트가
	 * 걸렸다. 돈을 내기 전에 보는 증거라 적힌 대로여야 한다.
	 */
	private static final String TOP_WORKS_SQL = """
			SELECT creator_id, artwork_id, title, object_key, style_id, rating_milli
			  FROM (
			    SELECT artwork.creator_id                AS creator_id,
			           artwork.id                        AS artwork_id,
			           artwork.title                     AS title,
			           COALESCE(artwork.image_thumb_object_key, artwork.image_object_key) AS object_key,
			           primary_style.tag_id              AS style_id,
			           COALESCE(rating.rating_milli, 0)  AS rating_milli,
			           ROW_NUMBER() OVER (
			               PARTITION BY artwork.creator_id
			               ORDER BY COALESCE(rating.rating_milli, 0) DESC, artwork.id ASC
			           ) AS seat
			      FROM artworks artwork
			      JOIN artwork_tags primary_style
			        ON primary_style.artwork_id = artwork.id
			       AND primary_style.primary_style = true
			      LEFT JOIN artwork_ratings rating ON rating.artwork_id = artwork.id
			     WHERE artwork.creator_id IN (:mentorIds)
			       AND artwork.status = 'ACTIVE'
			       AND artwork.hidden = false
			       AND EXISTS (
			         SELECT 1
			           FROM artwork_ratings r
			           JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE'
			           JOIN artwork_tags s ON s.artwork_id = a.id AND s.primary_style = true
			          WHERE a.creator_id = artwork.creator_id
			            AND s.tag_id = primary_style.tag_id
			            AND r.comparison_count >= :minMatches
			         HAVING count(*) >= :topWorks)
			  ) ranked
			 WHERE seat <= :perMentor
			 ORDER BY creator_id, seat
			""";

	/** 공개에 동의한 답변만. 동의 안 한 대화를 미리보기로 내보내면 안 된다. */
	private static final String ARCHIVED_ANSWERS = """
			SELECT t.id AS thread_id, t.style_tag_id AS style_id, t.question AS question,
			       t.answer_text AS answer_text, t.helpful AS helpful, t.answered_at AS answered_at
			  FROM mentoring_threads t
			 WHERE t.mentor_id = :mentorId
			   AND t.archived = true
			   AND t.answer_text IS NOT NULL
			 ORDER BY t.answered_at DESC
			 LIMIT :limit
			""";

	private final JdbcClient jdbcClient;

	JdbcMentorQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Card> cards(long viewerId, Long styleTagId) {
		return jdbcClient.sql(CARDS)
				.param("viewerId", viewerId)
				.param("styleTagId", styleTagId)
				.param("defaultLimit", DEFAULT_DAILY_LIMIT)
				.param("defaultPrice", DEFAULT_PRICE)
				.param("since", startOfToday())
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query(JdbcMentorQuery::toCard)
				.list();
	}

	@Override
	public Optional<Card> card(long viewerId, long mentorId) {
		// 프로필은 화풍으로 거르지 않는다. 그 사람이 가르치는 화풍 전부를 보여주는 자리다
		return jdbcClient.sql(CARDS + " AND u.user_id = :mentorId")
				.param("viewerId", viewerId)
				.param("styleTagId", null)
				.param("mentorId", mentorId)
				.param("defaultLimit", DEFAULT_DAILY_LIMIT)
				.param("defaultPrice", DEFAULT_PRICE)
				.param("since", startOfToday())
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query(JdbcMentorQuery::toCard)
				.optional();
	}

	@Override
	public List<Standing> standings(List<Long> mentorIds) {
		if (mentorIds.isEmpty()) {
			return List.of();
		}
		return jdbcClient.sql(STANDINGS)
				.param("mentorIds", mentorIds)
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query((resultSet, rowNumber) -> new Standing(
						resultSet.getLong("creator_id"),
						String.valueOf(resultSet.getLong("style_id")),
						resultSet.getLong("score_milli"),
						resultSet.getLong("works")))
				.list();
	}

	@Override
	public List<Work> topWorks(List<Long> mentorIds, int perMentor) {
		if (mentorIds.isEmpty()) {
			return List.of();
		}
		return jdbcClient.sql(TOP_WORKS_SQL)
				.param("mentorIds", mentorIds)
				.param("perMentor", perMentor)
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query((resultSet, rowNumber) -> new Work(
						resultSet.getLong("creator_id"),
						resultSet.getLong("artwork_id"),
						resultSet.getString("title"),
						resultSet.getString("object_key"),
						String.valueOf(resultSet.getLong("style_id")),
						resultSet.getLong("rating_milli")))
				.list();
	}

	@Override
	public List<AnswerPreview> archivedAnswers(long mentorId, int limit) {
		return jdbcClient.sql(ARCHIVED_ANSWERS)
				.param("mentorId", mentorId)
				.param("limit", limit)
				.query((resultSet, rowNumber) -> {
					String text = resultSet.getString("answer_text");
					OffsetDateTime at = resultSet.getObject("answered_at", OffsetDateTime.class);
					return new AnswerPreview(
							resultSet.getLong("thread_id"),
							String.valueOf(resultSet.getLong("style_id")),
							resultSet.getString("question"),
							// 미리보기다. 전문을 주면 열람료를 낼 이유가 없어진다
							text.length() <= 120 ? text : text.substring(0, 120) + "…",
							resultSet.getObject("helpful", Boolean.class),
							at == null ? null : at.toInstant());
				})
				.list();
	}

	private static Card toCard(ResultSet resultSet, int rowNumber) throws SQLException {
		return new Card(
				resultSet.getLong("user_id"),
				resultSet.getString("handle"),
				resultSet.getString("nickname"),
				resultSet.getString("profile_image"),
				resultSet.getString("wallet_address"),
				resultSet.getInt("price"),
				resultSet.getInt("daily_limit"),
				resultSet.getLong("today_count"),
				resultSet.getLong("responded_count"),
				resultSet.getLong("ignored_count"),
				resultSet.getLong("answered_count"),
				// avg() 는 numeric 이다. Double 로 바로 못 받는다
				hours(resultSet.getBigDecimal("response_hours")),
				resultSet.getLong("picked_by_me"));
	}

	/** {@code avg()} 는 numeric 이라 Double 로 바로 못 받는다. 응답한 적이 없으면 null 이다. */
	private static Double hours(java.math.BigDecimal value) {
		return value == null ? null : value.doubleValue();
	}

	private static OffsetDateTime startOfToday() {
		OffsetDateTime now = OffsetDateTime.now();
		return now.toLocalDate().atStartOfDay().atOffset(now.getOffset());
	}
}
