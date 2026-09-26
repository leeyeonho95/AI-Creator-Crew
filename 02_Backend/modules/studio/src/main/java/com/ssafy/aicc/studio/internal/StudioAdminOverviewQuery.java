package com.ssafy.aicc.studio.internal;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 관리자 대시보드의 Studio 몫(결정 #37 §3.2). 생성 잡은 성공 여부를 가리지 않고 센다 — 「오늘 스튜디오가 얼마나 돌았나」가 묻는
 * 것이고 실패도 GPU 를 쓴 것이다.
 */
@Component
public class StudioAdminOverviewQuery {

	private final JdbcClient jdbc;

	StudioAdminOverviewQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public long generatesSince(Instant since) {
		return jdbc.sql("SELECT count(*) FROM studio_generate_jobs WHERE created_at >= :since")
				.param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
				.query(Long.class).single();
	}
}
