package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 조각 일부가 응답하지 않을 때(결정 #37 §3). Evaluation·Studio 주소를 닫힌 포트로 두고, 바탕 조각(Identity·Artwork)만 산 경우를
 * 본다 — 화면은 503 이 아니라 그 칸을 비우고 {@code unavailable} 에 적는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"AICC_SERVICE_INTERNAL_KEY=admin-key",
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=admin-key",
		"aicc.composition.internal.enabled=true",
		"aicc.composition.remote.enabled=true",
		"aicc.composition.remote.internal-key=admin-key",
		"aicc.composition.remote.evaluation-base-url=http://127.0.0.1:1",
		"aicc.composition.remote.studio-base-url=http://127.0.0.1:1",
		"aicc.composition.remote.mentoring-base-url=http://127.0.0.1:1"
})
@AutoConfigureMockMvc
class AdminCompositionDegradedTests extends AdminCompositionTestSupport {

	private static final int PORT = freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		String self = "http://127.0.0.1:" + PORT;
		registry.add("server.port", () -> PORT);
		registry.add("aicc.composition.remote.identity-base-url", () -> self);
		registry.add("aicc.composition.remote.artwork-base-url", () -> self);
	}

	/** 투표 통계만 비고(null — 0 으로 지어내지 않는다) 나머지는 보인다 */
	@Test
	void showsTheUserListWithoutVoteStats() throws Exception {
		mockMvc.perform(get("/api/admin/users").param("q", handle).with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].works").value(2))
				.andExpect(jsonPath("$.data.items[0].status").value("REVIEW"))
				.andExpect(jsonPath("$.data.items[0].votes").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.items[0].unavailable").value(Matchers.contains("EVALUATION")))
				.andExpect(jsonPath("$.data.items[0].goldPassRate").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("EVALUATION")));
	}

	/** 대시보드는 503 을 내지 않는다. 빠진 조각 이름이 모인다 */
	@Test
	void showsTheDashboardWithoutTheMissingParts() throws Exception {
		mockMvc.perform(get("/api/admin/dashboard").with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.today.uploads").value(Matchers.greaterThanOrEqualTo(2)))
				.andExpect(jsonPath("$.data.today.sessions").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.today.generates").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.abuse[?(@.handle == '" + handle + "')].status").value(Matchers.contains("REVIEW")))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("EVALUATION", "STUDIO")));
	}

	/** 화풍 목록은 Artwork 로 서고 매치·평균 레이팅만 비었다(null) */
	@Test
	void showsStylesWithoutMatches() throws Exception {
		mockMvc.perform(get("/api/admin/styles").with(authentication(admin())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.styles[?(@.styleId == '" + styleId + "')].works")
						.value(Matchers.contains(Matchers.greaterThanOrEqualTo(2))))
				.andExpect(jsonPath("$.data.styles[?(@.styleId == '" + styleId + "')].matches")
						.value(Matchers.contains(Matchers.nullValue())))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("EVALUATION")));
	}

	/** 변경은 성공했지만 함께 보여 주는 통계가 빠진 한 줄 응답에도 unavailable 이 실린다(0 으로 지어내지 않는다) */
	@Test
	void marksTheSingleRowAfterAStyleToggleWhenStatsAreMissing() throws Exception {
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
						.post("/api/admin/styles/{id}/active", styleId).with(authentication(admin()))
						.with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"isActive\":false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.isActive").value(false))
				.andExpect(jsonPath("$.data.matches").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("EVALUATION")));
	}
}
