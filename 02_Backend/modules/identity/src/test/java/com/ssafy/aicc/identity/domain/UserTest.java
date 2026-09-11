package com.ssafy.aicc.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class UserTest {

	private static final Instant NOW = Instant.parse("2026-09-11T01:00:00Z");

	@Test
	void createsActiveUserWithDefaultRole() {
		User user = User.create(" AICC 사용자 ", NOW);

		assertThat(user.getNickname()).isEqualTo("AICC 사용자");
		assertThat(user.getRole()).isEqualTo(UserRole.USER);
		assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
		assertThat(user.getCreatedAt()).isEqualTo(NOW);
		assertThat(user.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	void rejectsBlankNickname() {
		assertThatThrownBy(() -> User.create("  ", NOW))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("nickname");
	}
}
