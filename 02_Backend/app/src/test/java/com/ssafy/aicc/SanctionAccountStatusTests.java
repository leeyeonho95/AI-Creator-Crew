package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.identity.application.SanctionService;
import com.ssafy.aicc.identity.application.UserStatusService;
import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/**
 * 제재 단계와 계정 상태를 맞춘다(결정 #35, V52). 제재가 건 정지만 제재가 풀고, 다른 길(계정 상태 명령)로 정지된 계정과 탈퇴
 * 계정은 건드리지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=status-key"
})
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
class SanctionAccountStatusTests {

	@Autowired
	private SanctionService sanctions;

	@Autowired
	private UserStatusService statuses;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private org.springframework.test.web.servlet.MockMvc mockMvc;

	private long userId;
	private long adminId;

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 6);
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "sa" + suffix).query(Long.class).single();
		adminId = jdbc.sql("INSERT INTO users (nickname, role) VALUES (:n, 'ADMIN') RETURNING id")
				.param("n", "sb" + suffix).query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity.user_sanctions WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM identity_outbox WHERE aggregate_id IN (:ids)")
				.param("ids", java.util.List.of(Long.toString(userId), Long.toString(adminId))).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)").param("a", userId).param("b", adminId).update();
	}

	/** 정지에서 검토로 내리면 계정이 돌아오고 보상도 막지 않는다 */
	@Test
	void suspendedToReviewRestoresTheAccount() {
		sanctions.apply(userId, UserSanctionStatus.SUSPENDED, "반복 어뷰징", adminId);
		assertThat(accountStatus()).isEqualTo("SUSPENDED");

		sanctions.apply(userId, UserSanctionStatus.REVIEW, "소명 확인", adminId);

		assertThat(accountStatus()).isEqualTo("ACTIVE");
		assertThat(sanctions.rewardBlocked(userId)).isFalse();
		assertThat(heldBySanction()).isFalse();
	}

	/** 정지에서 보상 차단으로 내리면 계정은 돌아오고 보상은 계속 막힌다 */
	@Test
	void suspendedToRewardBlockedRestoresTheAccountButKeepsRewardsBlocked() {
		sanctions.apply(userId, UserSanctionStatus.SUSPENDED, "반복 어뷰징", adminId);
		sanctions.apply(userId, UserSanctionStatus.SUSPENDED, "같은 단계를 다시 정해도", adminId);
		assertThat(heldBySanction()).isTrue();

		sanctions.apply(userId, UserSanctionStatus.REWARD_BLOCKED, "보상만 막는다", adminId);

		assertThat(accountStatus()).isEqualTo("ACTIVE");
		assertThat(sanctions.rewardBlocked(userId)).isTrue();
	}

	/** 계정 상태 명령으로 따로 정지된 계정은 제재 단계를 내려도(정상 포함) 풀리지 않는다 */
	@Test
	void leavesAnIndependentSuspensionAlone() {
		statuses.suspend(userId, Instant.now());
		sanctions.apply(userId, UserSanctionStatus.SUSPENDED, "이미 정지된 계정", adminId);
		assertThat(heldBySanction()).isFalse();

		sanctions.apply(userId, UserSanctionStatus.REVIEW, "검토로", adminId);
		assertThat(accountStatus()).isEqualTo("SUSPENDED");
		sanctions.apply(userId, UserSanctionStatus.NORMAL, "정상으로", adminId);
		assertThat(accountStatus()).isEqualTo("SUSPENDED");
	}

	/** 탈퇴 계정은 어떤 단계로도 되살아나지 않는다 */
	@Test
	void neverRestoresAWithdrawnAccount() {
		sanctions.apply(userId, UserSanctionStatus.SUSPENDED, "반복 어뷰징", adminId);
		jdbc.sql("UPDATE users SET status = 'WITHDRAWN' WHERE id = :id").param("id", userId).update();

		sanctions.apply(userId, UserSanctionStatus.REWARD_BLOCKED, "보상만", adminId);
		assertThat(accountStatus()).isEqualTo("WITHDRAWN");
		sanctions.apply(userId, UserSanctionStatus.NORMAL, "정상", adminId);
		assertThat(accountStatus()).isEqualTo("WITHDRAWN");
	}

	/**
	 * 계정 상태 명령이 계정을 되살리면 제재가 쥔 정지는 끝난다. 그 뒤 명령으로 따로 건 정지는 제재 단계를 내려도 풀리지 않는다.
	 */
	@Test
	void forgetsTheSanctionHoldOnceTheStatusCommandRestoresTheAccount() throws Exception {
		sanctions.apply(userId, UserSanctionStatus.SUSPENDED, "반복 어뷰징", adminId);
		statusCommand("ACTIVE");
		assertThat(heldBySanction()).isFalse();
		statusCommand("SUSPENDED");

		sanctions.apply(userId, UserSanctionStatus.REVIEW, "검토로", adminId);

		assertThat(accountStatus()).isEqualTo("SUSPENDED");
	}

	/** Identity 정책 자체도 자기 제재를 막는다(원격으로 직접 불러도) */
	@Test
	void refusesSelfSanctionInThePolicy() {
		org.assertj.core.api.Assertions.assertThatThrownBy(
						() -> sanctions.apply(adminId, UserSanctionStatus.NORMAL, "자기", adminId))
				.isInstanceOf(com.ssafy.aicc.common.error.BusinessException.class)
				.extracting(e -> ((com.ssafy.aicc.common.error.BusinessException) e).errorCode().code())
				.isEqualTo("SELF_SANCTION_FORBIDDEN");
	}

	private void statusCommand(String status) throws Exception {
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
						.post("/internal/v1/users/{id}/status", userId)
						.header("X-Internal-Api-Key", "status-key")
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("{\"status\":\"" + status + "\"}"))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
	}

	private String accountStatus() {
		return jdbc.sql("SELECT status FROM users WHERE id = :id").param("id", userId).query(String.class).single();
	}

	private boolean heldBySanction() {
		return jdbc.sql("SELECT account_suspended_by_sanction FROM identity.user_sanctions WHERE user_id = :id")
				.param("id", userId).query(Boolean.class).single();
	}
}
