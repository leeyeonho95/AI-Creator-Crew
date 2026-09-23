package com.ssafy.aicc.mentoring.adapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.mentoring.service.MentoringQuery;
import com.ssafy.aicc.mentoring.service.MentoringPolicy;

@Component
class JdbcMentoringQuery implements MentoringQuery {

	/** 멘토가 한도를 안 정했을 때. <b>설정 화면과 같은 값을 써야 한다</b> — {@link MentoringPolicy} */
	private static final int DEFAULT_DAILY_LIMIT = MentoringPolicy.DEFAULT_DAILY_LIMIT;

	private static final String ROW = """
			SELECT t.id                AS thread_id,
			       t.status            AS status,
			       t.asker_id          AS asker_id,
			       asker.handle        AS asker_handle,
			       asker.nickname      AS asker_nickname,
			       t.mentor_id         AS mentor_id,
			       mentor.handle       AS mentor_handle,
			       mentor.nickname     AS mentor_nickname,
			       t.style_tag_id      AS style_id,
			       t.question          AS question,
			       t.artwork_id        AS artwork_id,
			       COALESCE(a.image_thumb_object_key, a.image_object_key) AS object_key,
			       t.price             AS price,
			       t.asked_at          AS asked_at,
			       t.expires_at        AS expires_at,
			       t.escrow_request_id AS escrow_request_id
			""";

	private static final String FROM = """
			  FROM mentoring_threads t
			  -- 표시용 이름은 사용자 읽기 모델에서 읽는다(MSA 2b, users 를 JOIN 하지 않는다)
			  JOIN user_profiles asker  ON asker.user_id  = t.asker_id
			  JOIN user_profiles mentor ON mentor.user_id = t.mentor_id
			  LEFT JOIN artworks a ON a.id = t.artwork_id
			""";

	/**
	 * 응답률·평균 응답시간·오늘 받은 수를 <b>한 번에</b> 센다.
	 *
	 * <p>목록이 멘토마다 이걸 부르면 N+1 이 된다. 지금은 받은 요청함에서만 쓰므로 한 명분이다.
	 *
	 * <p>{@code responded_at} 은 수락·거절에, {@code answered_at} 은 답변에 찍힌다. 바로 답을 쓴
	 * 경우 수락을 건너뛰므로 <b>둘 중 먼저 찍힌 것</b>이 실제 응답 시각이다.
	 */
	private static final String COUNTERS = """
			SELECT
			  (SELECT count(*) FROM mentoring_threads
			    WHERE mentor_id = :userId AND asked_at >= :since)                       AS today_count,
			  COALESCE(ms.daily_limit, :defaultLimit)                                   AS daily_limit,
			  count(*) FILTER (WHERE t.status IN ('ACCEPTED', 'ANSWERED', 'DECLINED'))  AS responded_count,
			  count(*) FILTER (WHERE t.status = 'EXPIRED')                              AS ignored_count,
			  count(*) FILTER (WHERE t.status = 'ANSWERED')                             AS answered_count,
			  avg(EXTRACT(EPOCH FROM (LEAST(
			        COALESCE(t.responded_at, t.answered_at),
			        COALESCE(t.answered_at, t.responded_at)) - t.asked_at)) / 3600.0)
			    FILTER (WHERE t.responded_at IS NOT NULL OR t.answered_at IS NOT NULL)  AS response_hours
			  FROM user_profiles u
			  LEFT JOIN mentor_settings ms ON ms.user_id = u.user_id
			  LEFT JOIN mentoring_threads t ON t.mentor_id = u.user_id
			 WHERE u.user_id = :userId
			 GROUP BY ms.daily_limit
			""";

	private final JdbcClient jdbcClient;

	JdbcMentoringQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Row> inbox(long mentorId) {
		return jdbcClient.sql(ROW + FROM + " WHERE t.mentor_id = :userId ORDER BY t.asked_at DESC")
				.param("userId", mentorId)
				.query(JdbcMentoringQuery::toRow)
				.list();
	}

	@Override
	public List<Row> mine(long askerId) {
		return jdbcClient.sql(ROW + FROM + " WHERE t.asker_id = :userId ORDER BY t.asked_at DESC")
				.param("userId", askerId)
				.query(JdbcMentoringQuery::toRow)
				.list();
	}

	@Override
	public Optional<Detail> thread(long threadId, long viewerId) {
		/* 남의 대화는 **없는 것처럼** 답한다. 403 을 주면 그 번호가 존재한다는 사실이 샌다 */
		return jdbcClient.sql(DETAIL)
				.param("threadId", threadId)
				.param("viewerId", viewerId)
				.query((resultSet, rowNumber) -> new Detail(
						toRow(resultSet, rowNumber),
						resultSet.getString("answer_text"),
						instant(resultSet, "answered_at"),
						resultSet.getObject("helpful", Boolean.class),
						resultSet.getBoolean("archived"),
						resultSet.getObject("artwork_width", Integer.class),
						resultSet.getObject("artwork_height", Integer.class)))
				.optional();
	}

	@Override
	public Counters counters(long mentorId) {
		return jdbcClient.sql(COUNTERS)
				.param("userId", mentorId)
				.param("since", OffsetDateTime.now().toLocalDate().atStartOfDay().atOffset(
						OffsetDateTime.now().getOffset()))
				.param("defaultLimit", DEFAULT_DAILY_LIMIT)
				.query((resultSet, rowNumber) -> new Counters(
						resultSet.getLong("today_count"),
						resultSet.getInt("daily_limit"),
						resultSet.getLong("responded_count"),
						resultSet.getLong("ignored_count"),
						resultSet.getLong("answered_count"),
						// avg() 는 numeric 이다. Double 로 바로 못 받는다
						hours(resultSet.getBigDecimal("response_hours"))))
				.optional()
				// 요청을 한 번도 안 받은 멘토는 GROUP BY 가 행을 안 낸다. 0 이 맞다
				.orElse(new Counters(0, DEFAULT_DAILY_LIMIT, 0, 0, 0, null));
	}

	/**
	 * 대화 한 건. {@link #ROW} 에 답변·평가·작품 크기를 더한다.
	 *
	 * <p><b>문자열 치환으로 붙이지 않는다.</b> ROW 의 한 줄을 기준으로 끼워 넣었더니 그 줄을
	 * 고치는 순간 치환이 조용히 안 먹고, 없는 칸을 읽다가 런타임에 터졌다. 눈에 보이게 적는다.
	 */
	private static final String DETAIL = ROW + """
			     , t.answer_text  AS answer_text
			     , t.answered_at  AS answered_at
			     , t.helpful      AS helpful
			     , t.archived     AS archived
			     , a.image_width  AS artwork_width
			     , a.image_height AS artwork_height
			""" + FROM
			+ " WHERE t.id = :threadId AND (t.asker_id = :viewerId OR t.mentor_id = :viewerId)";

	private static Row toRow(ResultSet resultSet, int rowNumber) throws SQLException {
		return new Row(
				resultSet.getLong("thread_id"),
				resultSet.getString("status"),
				resultSet.getLong("asker_id"),
				resultSet.getString("asker_handle"),
				resultSet.getString("asker_nickname"),
				resultSet.getLong("mentor_id"),
				resultSet.getString("mentor_handle"),
				resultSet.getString("mentor_nickname"),
				String.valueOf(resultSet.getLong("style_id")),
				resultSet.getString("question"),
				resultSet.getObject("artwork_id", Long.class),
				resultSet.getString("object_key"),
				resultSet.getInt("price"),
				instant(resultSet, "asked_at"),
				instant(resultSet, "expires_at"),
				resultSet.getString("escrow_request_id"));
	}

	/** {@code avg()} 는 numeric 이라 Double 로 바로 못 받는다. 응답한 적이 없으면 null 이다. */
	private static Double hours(java.math.BigDecimal value) {
		return value == null ? null : value.doubleValue();
	}

	private static Instant instant(ResultSet resultSet, String column) throws SQLException {
		OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}
}
