package com.ssafy.aicc.admin.adapter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.AdminDashboardQuery;

@Component
class JdbcAdminDashboardQuery implements AdminDashboardQuery {

	/**
	 * 네 숫자를 한 번에 센다.
	 *
	 * <p>작품은 <b>업로드가 끝난 것</b>만 센다. 자리만 잡고 올리다 만 행을 「오늘 올라온 작품」
	 * 으로 세면 실제보다 부풀려진다 - 유저 목록의 작품 수와도 기준이 어긋난다.
	 *
	 * <p>생성 잡은 성공 여부를 가리지 않는다. 「오늘 스튜디오가 얼마나 돌았나」가 묻는 것이고,
	 * 실패도 GPU 를 쓴 것이므로 세는 편이 맞다.
	 */
	private static final String SQL = """
			SELECT
				(SELECT count(*) FROM user_profiles
				  WHERE created_at >= :from) AS signups,
				(SELECT count(*) FROM artworks
				  WHERE created_at >= :from
					AND status NOT IN ('UPLOAD_PENDING', 'UPLOAD_EXPIRED')) AS uploads,
				(SELECT count(*) FROM play_sessions
				  WHERE created_at >= :from) AS sessions,
				(SELECT count(*) FROM studio_generate_jobs
				  WHERE created_at >= :from) AS generates
			""";

	private final JdbcClient jdbcClient;

	JdbcAdminDashboardQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public Today today(Instant from) {
		return jdbcClient.sql(SQL)
				.param("from", OffsetDateTime.ofInstant(from, ZoneOffset.UTC))
				.query((rs, rowNum) -> new Today(
						rs.getLong("signups"),
						rs.getLong("uploads"),
						rs.getLong("sessions"),
						rs.getLong("generates")))
				.single();
	}
}
