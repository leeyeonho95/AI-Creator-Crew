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

	@Test
	void changesNicknameAndUpdatedAt() {
		User user = User.create("기존닉네임", NOW);
		Instant changedAt = NOW.plusSeconds(10);

		user.changeNickname(" 새닉네임 ", changedAt);

		assertThat(user.getNickname()).isEqualTo("새닉네임");
		assertThat(user.getUpdatedAt()).isEqualTo(changedAt);
	}

	@Test
	void rejectsNicknameOutsideTwoToTwelveCharacters() {
		assertThatThrownBy(() -> User.create("한", NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> User.create("1234567890123", NOW))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
