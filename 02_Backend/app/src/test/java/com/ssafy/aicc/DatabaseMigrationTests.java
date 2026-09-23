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

	/**
	 * V38: Artwork 소유 표·함수가 artwork schema 에 있고, 다른 schema 에서 거기로 걸린 FK 가 없다. 이벤트 함수는
	 * 세션 검색 경로와 상관없이 artwork 를 본다.
	 */
	@Test
	void keepsArtworkTablesInTheirOwnSchemaWithoutForeignKeysFromOutside() {
		java.util.List<String> misplaced = jdbcClient.sql("""
				SELECT table_name FROM information_schema.tables
				WHERE table_name IN ('artworks', 'artwork_generation_metadata', 'tags', 'artwork_tags', 'ai_analysis_jobs',
				                     'ai_analysis_job_tags', 'artwork_registration_inbox', 'artwork_outbox',
				                     'artwork_event_state', 'creator_profiles', 'creator_event_inbox')
				  AND table_schema <> 'artwork'
				""").query(String.class).list();
		assertThat(misplaced).isEmpty();

		Integer foreignKeys = jdbcClient.sql("""
				SELECT count(*) FROM pg_constraint c JOIN pg_class target ON target.oid = c.confrelid
				WHERE c.contype = 'f' AND target.relnamespace = 'artwork'::regnamespace
				  AND c.connamespace <> 'artwork'::regnamespace
				""").query(Integer.class).single();
		assertThat(foreignKeys).isZero();

		java.util.List<String> functions = jdbcClient.sql("""
				SELECT p.proname || ':' || array_to_string(p.proconfig, ',') FROM pg_proc p
				WHERE p.proname LIKE 'artwork_event_%' ORDER BY p.proname
				""").query(String.class).list();
		// snapshot·sync(V37), remember·mark·mark_tag·flush(V40)
		assertThat(functions).hasSize(6)
				.allSatisfy(function -> assertThat(function).endsWith(":search_path=artwork, pg_catalog"));
	}

	/** V42: Evaluation 표·시퀀스가 evaluation schema 에 있고, 다른 schema 에서 거기로 걸린 FK 가 없다 */
	@Test
	void keepsEvaluationTablesInTheirOwnSchema() {
		java.util.List<String> misplaced = jdbcClient.sql("""
				SELECT c.relname FROM pg_class c
				WHERE c.relname IN ('play_sessions', 'votes', 'artwork_ratings', 'rating_history', 'game_sessions',
				                    'reward_claim_id_seq', 'vote_processing_seq')
				  AND c.relnamespace <> 'evaluation'::regnamespace
				""").query(String.class).list();
		assertThat(misplaced).isEmpty();
		Integer foreignKeys = jdbcClient.sql("""
				SELECT count(*) FROM pg_constraint c JOIN pg_class target ON target.oid = c.confrelid
				WHERE c.contype = 'f' AND target.relnamespace = 'evaluation'::regnamespace
				  AND c.connamespace <> 'evaluation'::regnamespace
				""").query(Integer.class).single();
		assertThat(foreignKeys).isZero();
	}

	/** V44: Studio 표와 잡 id 시퀀스가 studio schema 에 있고, 다른 schema 에서 거기로 걸린 FK 가 없다 */
	@Test
	void keepsStudioTablesInTheirOwnSchema() {
		java.util.List<String> misplaced = jdbcClient.sql("""
				SELECT c.relname FROM pg_class c
				WHERE c.relname IN ('studio_models', 'studio_generate_jobs', 'studio_generate_jobs_id_seq')
				  AND c.relnamespace <> 'studio'::regnamespace
				""").query(String.class).list();
		assertThat(misplaced).isEmpty();
		Integer foreignKeys = jdbcClient.sql("""
				SELECT count(*) FROM pg_constraint c JOIN pg_class target ON target.oid = c.confrelid
				WHERE c.contype = 'f' AND target.relnamespace = 'studio'::regnamespace
				  AND c.connamespace <> 'studio'::regnamespace
				""").query(Integer.class).single();
		assertThat(foreignKeys).isZero();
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
