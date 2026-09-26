package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Gateway 의 {@code /actuator/health/ready/<서비스>} 가 전달하는 readiness 가 무엇을 보는지 고정한다 — 애플리케이션 준비 상태와
 * DB 연결이다. liveness 는 DB 를 보지 않는다(DB 가 잠깐 끊겼다고 프로세스를 재시작하지 않게).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ReadinessGroupTests {

	@Autowired
	private HealthEndpointGroups groups;

	@Autowired
	private MockMvc mockMvc;

	@Test
	void readinessChecksTheApplicationStateAndTheDatabase() throws Exception {
		assertThat(groups.get("readiness").isMember("readinessState")).isTrue();
		assertThat(groups.get("readiness").isMember("db")).isTrue();
		assertThat(groups.get("liveness").isMember("db")).isFalse();

		mockMvc.perform(get("/actuator/health/readiness"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}
}
