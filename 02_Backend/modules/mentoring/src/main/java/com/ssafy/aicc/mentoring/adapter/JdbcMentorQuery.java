package com.ssafy.aicc.mentoring.adapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.mentoring.service.MentorQuery;
import com.ssafy.aicc.mentoring.service.MentoringPolicy;

@Component
class JdbcMentorQuery implements MentorQuery {

	/** 멘토가 한도·단가를 안 정했을 때. <b>설정 화면과 같은 값을 써야 한다</b> — {@link MentoringPolicy} */
	private static final int DEFAULT_DAILY_LIMIT = MentoringPolicy.DEFAULT_DAILY_LIMIT;
	private static final int DEFAULT_PRICE = MentoringPolicy.DEFAULT_PRICE;

	/** 빈 목록을 {@code IN ()} 으로 보내면 문법 오류다. 있을 수 없는 번호 하나로 채운다 */
	private static final List<Long> NOBODY = List.of(-1L);

	/**
	 * 멘토 카드의 뼈대. 사람은 Mentoring 회원 읽기 모델(V53), 설정은 Mentoring 소유 표에서 읽는다.
	 *
	 * <p>응답 지표를 스칼라 서브쿼리로 뽑는다. JOIN 으로 묶으면 요청 수가 곱해져 같은 행을 여러 번 센다.
	 *
	 * <p>자격은 Evaluation 이 준 번호({@code :qualifiedIds})와 수동 부여({@code is_mentor}, {@code :includeManual} 일 때)로 본다.
	 */
	private static final String CARDS = """
			SELECT u.user_id                                  AS user_id,
			       u.handle                                   AS handle,
			       u.nickname                                 AS nickname,
			       u.profile_image                            AS profile_image,
			       u.wallet_address                           AS wallet_address,
			       COALESCE(ms.price, :defaultPrice)          AS price,
			       COALESCE(ms.daily_limit, :defaultLimit)    AS daily_limit,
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
			           AND (t.responded_at IS NOT NULL OR t.answered_at IS NOT NULL)) AS response_hours
			  FROM mentoring.member_profiles u
			  LEFT JOIN mentor_settings ms ON ms.user_id = u.user_id
			 WHERE u.status = 'ACTIVE'
			   AND u.user_id <> :viewerId
			   AND COALESCE(ms.opted_out, false) = false
			   AND ((CAST(:includeManual AS boolean) AND u.is_mentor = true) OR u.user_id IN (:qualifiedIds))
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
	public List<Card> cards(long viewerId, Collection<Long> qualifiedIds, boolean includeManualMentors) {
		return jdbcClient.sql(CARDS)
				.param("viewerId", viewerId)
				.param("qualifiedIds", qualifiedIds.isEmpty() ? NOBODY : qualifiedIds)
				.param("includeManual", includeManualMentors)
				.param("defaultLimit", DEFAULT_DAILY_LIMIT)
				.param("defaultPrice", DEFAULT_PRICE)
				.param("since", startOfToday())
				.query(JdbcMentorQuery::toCard)
				.list();
	}

	@Override
	public Optional<Card> card(long viewerId, long mentorId, boolean qualified) {
		return jdbcClient.sql(CARDS + " AND u.user_id = :mentorId")
				.param("viewerId", viewerId)
				.param("qualifiedIds", qualified ? List.of(mentorId) : NOBODY)
				.param("includeManual", true)
				.param("mentorId", mentorId)
				.param("defaultLimit", DEFAULT_DAILY_LIMIT)
				.param("defaultPrice", DEFAULT_PRICE)
				.param("since", startOfToday())
				.query(JdbcMentorQuery::toCard)
				.optional();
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
				hours(resultSet.getBigDecimal("response_hours")));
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
