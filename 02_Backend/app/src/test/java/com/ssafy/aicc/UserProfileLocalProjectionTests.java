package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * app 단독 실행(운영 배포 모양)에서 사용자 읽기 모델이 relay 없이 채워지는가.
 *
 * <p>다른 통합 테스트는 테스트 전용 트리거({@code R__mirror_users_to_user_profiles})가 {@code users} 를
 * {@code user_profiles} 로 비춰 "이벤트가 이미 도착한 상태"로 돈다. 그래서 <b>이벤트가 안 오는 경로의 회귀</b>를
 * 못 잡는다 — 2b② 검증에서 새 가입자가 관리자 목록에서 빠지고 제재가 404 인 것이 그렇게 숨어 있었다. 여기서는
 * 트리거를 끄고 기본 설정(프로필 relay 꺼짐) 그대로 실제 가입·닉네임 변경을 탄다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class UserProfileLocalProjectionTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long adminId;
	private String handle;

	@BeforeEach
	void setUp() {
		// 관리자는 트리거가 켜진 채로 만든다. 여기서 보려는 것은 새 가입자다
		adminId = jdbc.sql("INSERT INTO users (nickname, role) VALUES (:n, 'ADMIN') RETURNING id")
				.param("n", "lpa" + UUID.randomUUID().toString().substring(0, 6))
				.query(Long.class).single();
		handle = "lp" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		jdbc.sql("ALTER TABLE users DISABLE TRIGGER test_mirror_user_profile").update();
	}

	@AfterEach
	void tearDown() {
		jdbc.sql("ALTER TABLE users ENABLE TRIGGER test_mirror_user_profile").update();
		List<Long> ids = jdbc.sql("SELECT id FROM users WHERE handle = :h OR id = :admin")
				.param("h", handle).param("admin", adminId).query(Long.class).list();
		for (long id : ids) {
			jdbc.sql("DELETE FROM user_sanctions WHERE user_id = :id OR decided_by = :id").param("id", id).update();
			jdbc.sql("DELETE FROM identity_event_inbox WHERE event_id LIKE :p").param("p", "identity:%:" + id + "%")
					.update();
			jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id = :id").param("id", Long.toString(id)).update();
			jdbc.sql("DELETE FROM user_profiles WHERE user_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artwork.creator_profiles WHERE user_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM evaluation.member_profiles WHERE user_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM evaluation.member_event_inbox WHERE event_id LIKE :p")
					.param("p", "identity:%:" + id + "%").update();
			jdbc.sql("DELETE FROM artwork.creator_event_inbox WHERE event_id LIKE :p")
					.param("p", "identity:%:" + id + "%").update();
			jdbc.sql("DELETE FROM auth_identities WHERE user_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
		}
	}

	/** 가입하자마자 읽기 모델에 있고, 관리자가 찾고 제재할 수 있다. outbox 는 받을 곳이 없으니 닫혀 있다 */
	@Test
	void aNewAccountIsVisibleToAdminsWithoutAnyRelay() throws Exception {
		String nickname = "로컬" + handle.substring(2, 6);
		mockMvc.perform(post("/api/auth/signup").with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"handle\":\"" + handle + "\",\"password\":\"Passw0rd!long\",\"nickname\":\""
								+ nickname + "\"}"))
				.andExpect(status().is2xxSuccessful());
		long userId = jdbc.sql("SELECT id FROM users WHERE handle = :h").param("h", handle)
				.query(Long.class).single();

		assertThat(readModelNickname(userId)).isEqualTo(nickname);
		// Artwork 의 창작자 읽기 모델(V38)·Evaluation 의 회원 읽기 모델(V43)도 같은 트랜잭션에서 받는다
		assertThat(creatorNickname(userId)).isEqualTo(nickname);
		assertThat(jdbc.sql("SELECT nickname FROM evaluation.member_profiles WHERE user_id = :id").param("id", userId)
				.query(String.class).optional()).contains(nickname);
		assertThat(outboxStatuses(userId)).containsOnly("DELIVERED");

		mockMvc.perform(get("/api/admin/users").param("q", handle).with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1));
		mockMvc.perform(post("/api/admin/users/{handle}/sanction", handle).with(csrf()).with(authentication(admin()))
						.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"REVIEW\"}"))
				.andExpect(status().isOk());
	}

	/** 닉네임 변경도 같은 트랜잭션에서 읽기 모델에 닿는다 */
	@Test
	void aRenameReachesTheReadModelImmediately() throws Exception {
		mockMvc.perform(post("/api/auth/signup").with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"handle\":\"" + handle + "\",\"password\":\"Passw0rd!long\",\"nickname\":\"바꾸기"
								+ handle.substring(2, 6) + "\"}"))
				.andExpect(status().is2xxSuccessful());
		long userId = jdbc.sql("SELECT id FROM users WHERE handle = :h").param("h", handle)
				.query(Long.class).single();

		String renamed = "새이름" + handle.substring(2, 6);
		mockMvc.perform(patch("/api/users/me").with(csrf()).with(authentication(user(userId)))
						.contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"" + renamed + "\"}"))
				.andExpect(status().isOk());

		assertThat(readModelNickname(userId)).isEqualTo(renamed);
		assertThat(creatorNickname(userId)).isEqualTo(renamed);
		assertThat(outboxStatuses(userId)).hasSize(2).containsOnly("DELIVERED");
	}

	private String readModelNickname(long userId) {
		return jdbc.sql("SELECT nickname FROM user_profiles WHERE user_id = :id")
				.param("id", userId).query(String.class).optional().orElse(null);
	}

	private String creatorNickname(long userId) {
		return jdbc.sql("SELECT nickname FROM artwork.creator_profiles WHERE user_id = :id")
				.param("id", userId).query(String.class).optional().orElse(null);
	}

	private List<String> outboxStatuses(long userId) {
		return jdbc.sql("SELECT status FROM identity_outbox WHERE aggregate_id = :id"
						+ " AND event_type IN ('identity.user-created.v1', 'identity.profile-changed.v1')")
				.param("id", Long.toString(userId)).query(String.class).list();
	}

	private UsernamePasswordAuthenticationToken admin() {
		return new UsernamePasswordAuthenticationToken(
				new AdminArtworkReviewApiTests.TestPrincipal(adminId), null,
				List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
	}

	private UsernamePasswordAuthenticationToken user(long userId) {
		return new UsernamePasswordAuthenticationToken(
				new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE), null,
				List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
