package com.ssafy.aicc.identity.profile;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.ProfileFragments.ProfileCard;

/**
 * 프로필의 Identity 몫 — 사람 자체의 값(결정 #37 §5). 활동 중인 계정만 본다 — 정지·탈퇴한 사람의 프로필을 내보내지 않는다.
 * 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 */
@Component
public class ProfileCardQuery {

	private final JdbcClient jdbc;

	ProfileCardQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<ProfileCard> find(long userId) {
		return jdbc.sql("""
						SELECT handle, nickname, profile_image, public_profile, is_mentor, created_at
						  FROM users
						 WHERE id = :userId AND status = 'ACTIVE'
						""")
				.param("userId", userId)
				.query((rs, row) -> new ProfileCard(rs.getString("handle"), rs.getString("nickname"),
						rs.getString("profile_image"), rs.getBoolean("public_profile"), rs.getBoolean("is_mentor"),
						rs.getObject("created_at", OffsetDateTime.class)))
				.optional();
	}
}
