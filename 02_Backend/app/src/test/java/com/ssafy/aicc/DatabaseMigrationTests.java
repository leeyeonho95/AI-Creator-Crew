package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class DatabaseMigrationTests {

	@Autowired
	private JdbcClient jdbcClient;

	@Test
	void appliesEachMigrationOnce() {
		Integer appliedCount = jdbcClient.sql("""
				SELECT count(*)
				FROM flyway_schema_history
				WHERE version = '1' AND success
				""")
				.query(Integer.class)
				.single();

		assertThat(appliedCount).isOne();

		Integer nicknameMigrationCount = jdbcClient.sql("""
				SELECT count(*)
				FROM flyway_schema_history
				WHERE version = '1.1' AND success
				""")
				.query(Integer.class)
				.single();
		assertThat(nicknameMigrationCount).isOne();
	}

	@Test
	void createsUserWithDatabaseDefaults() {
		Long userId = createUser("aicc-user");

		UserDefaults defaults = jdbcClient.sql("""
				SELECT role, status, is_mentor, version
				FROM users
				WHERE id = :userId
				""")
				.param("userId", userId)
				.query(UserDefaults.class)
				.single();

		assertThat(defaults.role()).isEqualTo("USER");
		assertThat(defaults.status()).isEqualTo("ACTIVE");
		assertThat(defaults.isMentor()).isFalse();
		assertThat(defaults.version()).isZero();
	}

	@Test
	void rejectsDuplicateProviderIdentity() {
		Long firstUserId = createUser("first-user");
		Long secondUserId = createUser("second-user");
		createIdentity(firstUserId, "KAKAO", "provider-user-1");

		assertThatThrownBy(() -> createIdentity(secondUserId, "KAKAO", "provider-user-1"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsMoreThanOneIdentityForUser() {
		Long userId = createUser("single-user");
		createIdentity(userId, "KAKAO", "kakao-user");

		assertThatThrownBy(() -> createIdentity(userId, "GOOGLE", "google-user"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsUnsupportedUserStatus() {
		assertThatThrownBy(() -> jdbcClient.sql("""
				INSERT INTO users (nickname, status)
				VALUES (:nickname, :status)
				""")
				.param("nickname", "bad-status")
				.param("status", "DELETED")
				.update())
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsCaseInsensitiveDuplicateNickname() {
		createUser("Artist");

		assertThatThrownBy(() -> createUser("artist"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsNicknameShorterThanServicePolicy() {
		assertThatThrownBy(() -> createUser("한"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsNicknameLongerThanServicePolicy() {
		assertThatThrownBy(() -> createUser("1234567890123"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	private Long createUser(String nickname) {
		return jdbcClient.sql("""
				INSERT INTO users (nickname)
				VALUES (:nickname)
				RETURNING id
				""")
				.param("nickname", nickname)
				.query(Long.class)
				.single();
	}

	private void createIdentity(Long userId, String provider, String providerUserId) {
		jdbcClient.sql("""
				INSERT INTO auth_identities (user_id, provider, provider_user_id)
				VALUES (:userId, :provider, :providerUserId)
				""")
				.param("userId", userId)
				.param("provider", provider)
				.param("providerUserId", providerUserId)
				.update();
	}

	private record UserDefaults(String role, String status, boolean isMentor, long version) {
	}
}
