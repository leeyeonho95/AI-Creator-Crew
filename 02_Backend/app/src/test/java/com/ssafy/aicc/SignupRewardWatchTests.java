package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.identity.outbox.SignupRewardWatch;

/**
 * 가입 보상 전달 감시(6단계 정책 10). 10분 넘게 PENDING 인 가입 보상이 생기면 감시 API 가 세고 경고 로그를 한 번 남기며, 전달되면
 * 0 으로 돌아오고 해소 로그를 한 번 남긴다. 운영 알림은 이 API 를 읽는 인프라 감시 Job 이 상태가 바뀔 때만 보낸다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=watch-key"
})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SignupRewardWatchTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private SignupRewardWatch watch;

	private String eventId;

	@BeforeEach
	void clean() {
		// 다른 테스트가 남긴 가입 보상이 세어지지 않게 한다
		jdbc.sql("DELETE FROM identity_outbox WHERE event_type = 'identity.wallet-linked.v1'").update();
		eventId = "identity:wallet-linked:watch-" + UUID.randomUUID();
		watch.check();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM identity_outbox WHERE event_id = :e").param("e", eventId).update();
	}

	@Test
	void countsOverduePendingRewardsAndClearsAfterDelivery(CapturedOutput output) throws Exception {
		// 방금 생긴 PENDING 은 지연이 아니다
		pending(OffsetDateTime.now().minusMinutes(2));
		overdue().andExpect(jsonPath("$.data.overdue").value(0)).andExpect(jsonPath("$.data.thresholdMinutes").value(10));

		jdbc.sql("UPDATE identity_outbox SET occurred_at = :at WHERE event_id = :e")
				.param("at", OffsetDateTime.now().minusMinutes(11)).param("e", eventId).update();
		overdue().andExpect(jsonPath("$.data.overdue").value(1))
				.andExpect(jsonPath("$.data.oldestOccurredAt").isNotEmpty());
		assertThat(watch.check().overdue()).isOne();
		assertThat(watch.check().overdue()).isOne();
		assertThat(output.getOut().split("SIGNUP_REWARD_PENDING_OVERDUE", -1)).hasSize(2);

		// 전달되면 해소된다
		jdbc.sql("UPDATE identity_outbox SET status = 'DELIVERED', delivered_at = now() WHERE event_id = :e")
				.param("e", eventId).update();
		overdue().andExpect(jsonPath("$.data.overdue").value(0));
		assertThat(watch.check().overdue()).isZero();
		assertThat(output.getOut()).contains("SIGNUP_REWARD_PENDING_RECOVERED");
	}

	@Test
	void requiresTheInternalKey() throws Exception {
		mockMvc.perform(get("/internal/v1/ops/signup-rewards/overdue").header("X-Internal-Api-Key", "wrong"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/internal/v1/ops/signup-rewards/overdue")).andExpect(status().isUnauthorized());
	}

	private org.springframework.test.web.servlet.ResultActions overdue() throws Exception {
		return mockMvc.perform(get("/internal/v1/ops/signup-rewards/overdue").header("X-Internal-Api-Key", "watch-key"))
				.andExpect(status().isOk());
	}

	private void pending(OffsetDateTime occurredAt) {
		jdbc.sql("""
						INSERT INTO identity_outbox (event_id, event_type, schema_version, aggregate_id, payload, occurred_at)
						VALUES (:e, 'identity.wallet-linked.v1', 1, '1', '{}', :at)
						""")
				.param("e", eventId).param("at", occurredAt).update();
	}
}
