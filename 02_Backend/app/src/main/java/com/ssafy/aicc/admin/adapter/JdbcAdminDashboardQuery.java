package com.ssafy.aicc.admin.adapter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.AdminDashboardQuery;

/**
 * 오늘 가입 수. 사용자 읽기 모델({@code user_profiles})은 app 소유라 여기서 센다. 업로드·세션·생성은 주인 서비스 조각이다(결정 #37).
 */
@Component
class JdbcAdminDashboardQuery implements AdminDashboardQuery {

	private final JdbcClient jdbcClient;

	JdbcAdminDashboardQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public long signups(Instant from) {
		return jdbcClient.sql("SELECT count(*) FROM user_profiles WHERE created_at >= :from")
				.param("from", OffsetDateTime.ofInstant(from, ZoneOffset.UTC))
				.query(Long.class)
				.single();
	}
}
