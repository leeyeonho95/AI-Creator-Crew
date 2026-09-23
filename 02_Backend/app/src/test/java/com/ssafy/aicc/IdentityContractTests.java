package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import com.ssafy.aicc.identity.application.UserStatusService;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.repository.UserRepository;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.service.MySettingsQuery;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * Identity 가 다른 서비스와 맺는 계약(MSA 2a단계, {@code features/identity/msa-identity-service.md} §6).
 *
 * <ul>
 *   <li>내부 API — {@code GET /internal/v1/users/{id}}, {@code POST /internal/v1/users/{id}/status}.
 *       정본은 identity-service 이고, 같은 모듈이라 여기서는 설정으로 켜서 본다</li>
 *   <li>이벤트 — {@code identity.user-created}·{@code identity.profile-changed} 가 변경과 같은 트랜잭션에
 *       outbox 로 남는다. 받는 쪽(사용자 읽기 모델)은 2b 단계에서 생긴다</li>
 * </ul>
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=identity-test-key"
})
@AutoConfigureMockMvc
class IdentityContractTests {

	private static final String KEY = "identity-test-key";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private UserStatusService statuses;

	@Autowired
	private MySettingsQuery settings;

	@Autowired
	private UserRepository users;

	@Autowired
	private TransactionTemplate transactions;

	private long userId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname, handle, wallet_address) VALUES (:n, :h, :w) RETURNING id")
				.param("n", "ic-" + UUID.randomUUID().toString().substring(0, 6))
				.param("h", "ic" + UUID.randomUUID().toString().replace("-", "").substring(0, 10))
				.param("w", "0x" + "9".repeat(39) + "1")
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id = :id").param("id", Long.toString(userId)).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	// ── 내부 API ────────────────────────────────────────────

	@Test
	void answersTheUserForTheInternalKey() throws Exception {
		mockMvc.perform(get("/internal/v1/users/" + userId).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userId").value(Long.toString(userId)))
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.role").value("USER"))
				.andExpect(jsonPath("$.data.walletAddress").value("0x" + "9".repeat(39) + "1"));
	}

	@Test
	void refusesWithoutTheKeyAndHidesNothingElse() throws Exception {
		mockMvc.perform(get("/internal/v1/users/" + userId)).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/internal/v1/users/" + userId).header("X-Internal-Api-Key", "wrong"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/internal/v1/users/" + userId + "/status")
						.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SUSPENDED\"}"))
				.andExpect(status().isUnauthorized());
		assertThat(userStatus()).isEqualTo("ACTIVE");
	}

	@Test
	void answers404ForAnUnknownUser() throws Exception {
		mockMvc.perform(get("/internal/v1/users/999999999").header("X-Internal-Api-Key", KEY))
				.andExpect(status().isNotFound());
	}

	/** 정지·복구. 같은 상태 재요청은 그대로 성공하고 이벤트도 더 안 쌓인다 */
	@Test
	void suspendsAndRestoresIdempotently() throws Exception {
		changeStatus("SUSPENDED").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUSPENDED"));
		changeStatus("SUSPENDED").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUSPENDED"));
		assertThat(events("identity.profile-changed.v1")).hasSize(1);

		changeStatus("ACTIVE").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
		assertThat(events("identity.profile-changed.v1")).hasSize(2);
	}

	@Test
	void rejectsAnUnknownStatusAndAnImpossibleTransition() throws Exception {
		changeStatus("WITHDRAWN").andExpect(status().isBadRequest());
		jdbc.sql("UPDATE users SET status = 'WITHDRAWN' WHERE id = :id").param("id", userId).update();
		// 탈퇴 계정은 되살리지 않는다(User 규칙). 조용히 넘기지 않고 409 로 알린다
		changeStatus("ACTIVE").andExpect(status().isConflict());
	}

	// ── 이벤트 ─────────────────────────────────────────────

	@Test
	void recordsUserCreatedOnSignup() throws Exception {
		String handle = "ev" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		mockMvc.perform(post("/api/auth/signup").with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"handle\":\"" + handle + "\",\"password\":\"Passw0rd!long\",\"nickname\":\"가입"
								+ handle.substring(2, 6) + "\"}"))
				.andExpect(status().is2xxSuccessful());
		long created = jdbc.sql("SELECT id FROM users WHERE handle = :h").param("h", handle)
				.query(Long.class).single();
		try {
			List<Map<String, Object>> rows = jdbc.sql(
							"SELECT event_id, schema_version, payload FROM identity_outbox WHERE aggregate_id = :id")
					.param("id", Long.toString(created)).query().listOfRows();
			assertThat(rows).hasSize(1);
			assertThat(rows.get(0).get("event_id")).isEqualTo("identity:user-created:" + created);
			assertThat(((Number) rows.get(0).get("schema_version")).intValue()).isEqualTo(1);
			assertThat((String) rows.get(0).get("payload"))
					.contains("\"handle\":\"" + handle + "\"").contains("\"status\":\"ACTIVE\"");
		} finally {
			jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id = :id").param("id", Long.toString(created)).update();
			jdbc.sql("DELETE FROM auth_identities WHERE user_id = :id").param("id", created).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", created).update();
		}
	}

	/** 닉네임 변경마다 프로필 버전(profile_version)이 오르고, 그 값이 이벤트 id 에 들어간다 */
	@Test
	void recordsProfileChangedWithTheVersionOnNicknameChange() throws Exception {
		renameTo("새이름" + UUID.randomUUID().toString().substring(0, 3));
		renameTo("또바꿈" + UUID.randomUUID().toString().substring(0, 3));

		List<String> ids = events("identity.profile-changed.v1");
		assertThat(ids).hasSize(2);
		long version = jdbc.sql("SELECT profile_version FROM users WHERE id = :id").param("id", userId)
				.query(Long.class).single();
		assertThat(ids).contains("identity:profile-changed:" + userId + ":" + version);
	}

	@Test
	void recordsProfileChangedWhenThePhotoChanges() {
		settings.setProfileImage(userId, "avatars/" + userId + "/a.png");
		settings.clearProfileImage(userId);
		// 이미 비어 있으면 바뀐 것이 없다
		settings.clearProfileImage(userId);

		assertThat(events("identity.profile-changed.v1")).hasSize(2);
	}

	/**
	 * 사진(raw SQL)과 닉네임(JPA)을 한 트랜잭션에서 바꿔도 낙관적 잠금이 부딪히지 않는다. 사진 쪽이 JPA 의
	 * {@code users.version} 을 올리던 때는 여기서 실패했다(2a 검증에서 재현). 이벤트는 두 번, 순서 번호는 1·2
	 */
	@Test
	void photoAndNicknameChangesDoNotFightOverTheEntityVersion() {
		transactions.executeWithoutResult(status -> {
			User user = users.findById(userId).orElseThrow();
			settings.setProfileImage(userId, "avatars/" + userId + "/b.png");
			user.changeNickname("같이" + UUID.randomUUID().toString().substring(0, 4), Instant.now());
			users.flush();
		});

		assertThat(events("identity.profile-changed.v1"))
				.containsExactly("identity:profile-changed:" + userId + ":1");
	}

	@Test
	void recordsProfileChangedOnlyWhenTheStatusReallyChanges() {
		statuses.restoreActive(userId, Instant.now());   // 이미 ACTIVE — 변화 없음
		statuses.suspend(userId, Instant.now());

		assertThat(events("identity.profile-changed.v1")).hasSize(1);
	}

	// ── 거들기 ──────────────────────────────────────────────

	private org.springframework.test.web.servlet.ResultActions changeStatus(String status) throws Exception {
		return mockMvc.perform(post("/internal/v1/users/" + userId + "/status")
				.header("X-Internal-Api-Key", KEY)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"" + status + "\",\"reason\":\"test\"}"));
	}

	private void renameTo(String nickname) throws Exception {
		mockMvc.perform(patch("/api/users/me").with(csrf()).with(authentication(actor()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"nickname\":\"" + nickname + "\"}"))
				.andExpect(status().isOk());
	}

	private List<String> events(String type) {
		return jdbc.sql("SELECT event_id FROM identity_outbox WHERE aggregate_id = :id AND event_type = :t ORDER BY id")
				.param("id", Long.toString(userId)).param("t", type)
				.query(String.class).list();
	}

	private String userStatus() {
		return jdbc.sql("SELECT status FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	private UsernamePasswordAuthenticationToken actor() {
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
