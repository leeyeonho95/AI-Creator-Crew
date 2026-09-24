package com.ssafy.aicc.mentoring.internal;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 내 프로필의 멘토링 요청·답변 수. <b>요청과 답변을 나눠 센다</b> — 한 숫자로 합치면 내가 물어본 것인지 내가 답해준 것인지 화면이
 * 말을 못 한다. 답변은 <b>실제로 답한 것만</b> 센다.
 */
@Component
public class MentoringCounts {

	private final JdbcClient jdbc;

	MentoringCounts(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Counts find(long userId) {
		return jdbc.sql("""
						SELECT (SELECT count(*) FROM mentoring_threads t WHERE t.asker_id = :userId) AS asked,
						       (SELECT count(*) FROM mentoring_threads t
						         WHERE t.mentor_id = :userId AND t.status = 'ANSWERED') AS answered
						""")
				.param("userId", userId)
				.query((rs, row) -> new Counts(rs.getLong("asked"), rs.getLong("answered")))
				.single();
	}

	public record Counts(long asked, long answered) {
	}
}
