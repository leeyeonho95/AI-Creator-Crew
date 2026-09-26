package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.MockMvc;

/**
 * MSA 스택의 app 은 Identity 이벤트를 받아 자기 표({@code user_profiles})에만 쓴다(6단계 정책 1). Artwork 의 {@code creator_profiles}·
 * Evaluation·Mentoring 의 {@code member_profiles} 는 각 서비스가 Identity 이벤트를 직접 받아 쓴다 — app 이 대신 쓰지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"AICC_SERVICE_INTERNAL_KEY=scope-key",
		"aicc.identity-events.local-read-models.enabled=false"
})
@AutoConfigureMockMvc
class IdentityEventInboxScopeTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "sc" + UUID.randomUUID().toString().substring(0, 6)).query(Long.class).single();
		jdbc.sql("DELETE FROM artwork.creator_profiles WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM evaluation.member_profiles WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM mentoring.member_profiles WHERE user_id = :id").param("id", userId).update();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void writesOnlyItsOwnReadModel() throws Exception {
		mockMvc.perform(post("/internal/v1/identity-events").header("X-Internal-Api-Key", "scope-key")
						.contentType(MediaType.APPLICATION_JSON).content("""
								{"eventId":"identity:profile-changed:%1$d:99","eventType":"identity.profile-changed.v1",
								 "schemaVersion":1,"occurredAt":"2026-09-24T00:00:00Z","aggregateId":"%1$d","traceId":"t",
								 "payload":{"userId":"%1$d","nickname":"범위확인","handle":"h%1$d","profileImageKey":null,
								            "status":"ACTIVE","isMentor":false,"walletAddress":null,"version":99,
								            "createdAt":"2026-09-01T00:00:00Z"}}
								""".formatted(userId)))
				.andExpect(status().isOk());

		assertThat(jdbc.sql("SELECT nickname FROM user_profiles WHERE user_id = :id").param("id", userId)
				.query(String.class).single()).isEqualTo("범위확인");
		assertThat(jdbc.sql("SELECT count(*) FROM artwork.creator_profiles WHERE user_id = :id").param("id", userId)
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM evaluation.member_profiles WHERE user_id = :id").param("id", userId)
				.query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM mentoring.member_profiles WHERE user_id = :id").param("id", userId)
				.query(Long.class).single()).isZero();
	}
}
