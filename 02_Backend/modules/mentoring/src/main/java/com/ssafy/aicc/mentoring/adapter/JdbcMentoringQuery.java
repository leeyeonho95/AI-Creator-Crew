package com.ssafy.aicc.mentoring.adapter;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.mentoring.port.MentoringArtworks;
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
			       t.price             AS price,
			       t.asked_at          AS asked_at,
			       t.expires_at        AS expires_at,
			       t.escrow_request_id AS escrow_request_id
			""";

	private static final String FROM = """
			  FROM mentoring_threads t
			  -- 표시용 이름은 Mentoring 회원 읽기 모델에서 읽는다(V53). 작품은 Artwork 에 따로 묻는다
			  JOIN mentoring.member_profiles asker  ON asker.user_id  = t.asker_id
			  JOIN mentoring.member_profiles mentor ON mentor.user_id = t.mentor_id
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
			  FROM mentoring.member_profiles u
			  LEFT JOIN mentor_settings ms ON ms.user_id = u.user_id
			  LEFT JOIN mentoring_threads t ON t.mentor_id = u.user_id
			 WHERE u.user_id = :userId
			 GROUP BY ms.daily_limit
			""";

	private static final Logger log = LoggerFactory.getLogger(JdbcMentoringQuery.class);

	private final JdbcClient jdbcClient;
	private final MentoringArtworks artworks;

	JdbcMentoringQuery(JdbcClient jdbcClient, MentoringArtworks artworks) {
		this.jdbcClient = jdbcClient;
		this.artworks = artworks;
	}

	@Override
	public List<Row> inbox(long mentorId) {
		return withArtworks(jdbcClient.sql(ROW + FROM + " WHERE t.mentor_id = :userId ORDER BY t.asked_at DESC")
				.param("userId", mentorId)
				.query(JdbcMentoringQuery::toRow)
				.list());
	}

	@Override
	public List<Row> mine(long askerId) {
		return withArtworks(jdbcClient.sql(ROW + FROM + " WHERE t.asker_id = :userId ORDER BY t.asked_at DESC")
				.param("userId", askerId)
				.query(JdbcMentoringQuery::toRow)
				.list());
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
						null,
						null))
				.optional()
				.map(this::withArtwork);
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
	 * 대화 한 건. {@link #ROW} 에 답변·평가를 더한다. 작품 크기는 Artwork 에 묻는다.
	 *
	 * <p><b>문자열 치환으로 붙이지 않는다.</b> ROW 의 한 줄을 기준으로 끼워 넣었더니 그 줄을
	 * 고치는 순간 치환이 조용히 안 먹고, 없는 칸을 읽다가 런타임에 터졌다. 눈에 보이게 적는다.
	 */
	private static final String DETAIL = ROW + """
			     , t.answer_text  AS answer_text
			     , t.answered_at  AS answered_at
			     , t.helpful      AS helpful
			     , t.archived     AS archived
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
				null,
				resultSet.getInt("price"),
				instant(resultSet, "asked_at"),
				instant(resultSet, "expires_at"),
				resultSet.getString("escrow_request_id"));
	}

	/**
	 * 붙인 작품의 썸네일 키를 Artwork 에 한 번에 묻는다. <b>Artwork 가 응답하지 않으면 작품 칸만 비운다</b> — 대화·예치 상태는
	 * Mentoring 정본이라 작품 그림 때문에 요청함 전체를 막지 않는다(화면은 작품이 없는 요청과 같게 그린다).
	 */
	private List<Row> withArtworks(List<Row> rows) {
		List<Long> ids = rows.stream().map(Row::artworkId).filter(Objects::nonNull).distinct().toList();
		if (ids.isEmpty()) {
			return rows;
		}
		Map<Long, MentoringArtworks.Artwork> found = lookup(ids);
		return rows.stream().map(row -> withKey(row, found.get(row.artworkId()))).toList();
	}

	private Detail withArtwork(Detail detail) {
		Long artworkId = detail.row().artworkId();
		if (artworkId == null) {
			return detail;
		}
		MentoringArtworks.Artwork artwork = lookup(List.of(artworkId)).get(artworkId);
		return new Detail(withKey(detail.row(), artwork), detail.answerText(), detail.answeredAt(), detail.helpful(),
				detail.archived(), artwork == null ? null : artwork.width(), artwork == null ? null : artwork.height());
	}

	private Map<Long, MentoringArtworks.Artwork> lookup(List<Long> ids) {
		try {
			return artworks.find(ids);
		} catch (RuntimeException unavailable) {
			log.warn("작품 요약을 받지 못해 작품 칸을 비운다 artworkIds={} error={}", ids, unavailable.toString());
			return Map.of();
		}
	}

	private static Row withKey(Row row, MentoringArtworks.Artwork artwork) {
		if (artwork == null) {
			return row;
		}
		return new Row(row.threadId(), row.status(), row.askerId(), row.askerHandle(), row.askerNickname(),
				row.mentorId(), row.mentorHandle(), row.mentorNickname(), row.styleId(), row.question(),
				row.artworkId(), artwork.objectKey(), row.price(), row.askedAt(), row.expiresAt(), row.escrowRequestId());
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
