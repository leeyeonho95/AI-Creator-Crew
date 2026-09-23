package com.ssafy.aicc;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminUserApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbcClient;

	@Test
	void listsMatchingUserWithFrontendFields() throws Exception {
		UserFixture admin = user("admin", "ADMIN", "ACTIVE");
		UserFixture target = user("creator", "USER", "ACTIVE");

		mockMvc.perform(get("/api/admin/users")
					.param("q", target.handle().toUpperCase())
					.with(authentication(admin(admin.id()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].handle").value(target.handle()))
				.andExpect(jsonPath("$.data.items[0].nickname").value(target.nickname()))
				.andExpect(jsonPath("$.data.items[0].joinedAt").isNotEmpty())
				.andExpect(jsonPath("$.data.items[0].works").value(0))
				.andExpect(jsonPath("$.data.items[0].votes").value(0))
				.andExpect(jsonPath("$.data.items[0].goldPassRate").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].secPerPair").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].status").value("NORMAL"))
				.andExpect(jsonPath("$.data.items[0].note").value(nullValue()));
	}

	@Test
	void filtersSanctionsAndPrioritizesSuspendedAccount() throws Exception {
		UserFixture admin = user("admin", "ADMIN", "ACTIVE");
		String keyword = "z" + UUID.randomUUID().toString().substring(0, 5);
		UserFixture review = user(keyword + "r", "USER", "ACTIVE");
		UserFixture blocked = user(keyword + "b", "USER", "ACTIVE");
		UserFixture suspended = user(keyword + "s", "USER", "SUSPENDED");
		sanction(review.id(), admin.id(), "REVIEW", "검토 중");
		sanction(blocked.id(), admin.id(), "REWARD_BLOCKED", "보상 차단");
		// 계정 자체가 정지되면 제재 표의 REVIEW보다 SUSPENDED가 우선한다.
		sanction(suspended.id(), admin.id(), "REVIEW", "정지 전 검토");

		mockMvc.perform(get("/api/admin/users")
					.param("q", keyword).param("filter", "review")
					.with(authentication(admin(admin.id()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].handle").value(review.handle()))
				.andExpect(jsonPath("$.data.items[0].status").value("REVIEW"))
				.andExpect(jsonPath("$.data.items[0].note").value("검토 중"));

		mockMvc.perform(get("/api/admin/users")
					.param("q", keyword).param("filter", "blocked")
					.with(authentication(admin(admin.id()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].handle").value(blocked.handle()))
				.andExpect(jsonPath("$.data.items[0].status").value("REWARD_BLOCKED"));

		mockMvc.perform(get("/api/admin/users")
					.param("q", keyword).param("filter", "suspended")
					.with(authentication(admin(admin.id()))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].handle").value(suspended.handle()))
				.andExpect(jsonPath("$.data.items[0].status").value("SUSPENDED"));
	}

	@Test
	void rejectsUnknownFilter() throws Exception {
		UserFixture admin = user("admin", "ADMIN", "ACTIVE");

		mockMvc.perform(get("/api/admin/users").param("filter", "unknown")
					.with(authentication(admin(admin.id()))))
				.andExpect(status().isBadRequest());
	}

	@Test
	void allowsOnlyAdmins() throws Exception {
		UserFixture regular = user("regular", "USER", "ACTIVE");

		mockMvc.perform(get("/api/admin/users"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/admin/users")
					.with(authentication(new UsernamePasswordAuthenticationToken(
							new TestPrincipal(regular.id()), null,
							List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
				.andExpect(status().isForbidden());
	}

	private UserFixture user(String label, String role, String status) {
		String unique = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		String handle = "v" + unique;
		String nickname = label + unique.substring(0, 5);
		long id = jdbcClient.sql("""
				INSERT INTO users (handle, nickname, role, status)
				VALUES (:handle, :nickname, :role, :status) RETURNING id
				""")
				.param("handle", handle).param("nickname", nickname)
				.param("role", role).param("status", status)
				.query(Long.class).single();
		return new UserFixture(id, handle, nickname);
	}

	private void sanction(long userId, long adminId, String status, String note) {
		jdbcClient.sql("""
				INSERT INTO user_sanctions (user_id, status, note, decided_by)
				VALUES (:userId, :status, :note, :adminId)
				""")
				.param("userId", userId).param("status", status)
				.param("note", note).param("adminId", adminId)
				.update();
	}

	private static UsernamePasswordAuthenticationToken admin(long userId) {
		return new UsernamePasswordAuthenticationToken(
				new TestPrincipal(userId), null,
				List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
	}

	private record UserFixture(long id, String handle, String nickname) {
	}

	private record TestPrincipal(Long userId)
			implements com.ssafy.aicc.common.security.AuthenticatedPrincipal {
	}
}
