package com.ssafy.aicc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

/**
 * local 프로필 전용 Play Session 검증 도구(`/dev/play-test`)가 실제 Redis 저장소와 추첨기로 흐름을 통과하는지 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LocalPlaySessionTestIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void servesLocalTestPageWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/dev/play-test"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
				.andExpect(content().string(containsString("Play Session 로컬 검증")));
	}

	@Test
	void listsFakeCandidates() throws Exception {
		mockMvc.perform(get("/dev/play/candidates"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(40)))
				.andExpect(jsonPath("$.data[0].workId").value("1"));
	}

	@Test
	void walksThroughStartNextConsumeAndComplete() throws Exception {
		String sessionId = startSession("{\"userId\":99,\"styleTagId\":1,\"mode\":\"RECOMMENDED\",\"targetPairs\":10}");

		MvcResult first = mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(3)))
				.andExpect(jsonPath("$.data.reusedCount").value(0))
				.andExpect(jsonPath("$.data.issuedCount").value(3))
				.andExpect(jsonPath("$.data.issueStatus").value("ISSUED"))
				.andExpect(jsonPath("$.data.pairs[*].reused", everyItem(is(false))))
				.andReturn();
		String pairId = JsonPath.read(first.getResponse().getContentAsString(), "$.data.pairs[0].pairId");

		// 새로고침 복원: 같은 요청은 같은 Pair를 재사용한다
		mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.reusedCount").value(3))
				.andExpect(jsonPath("$.data.issuedCount").value(0))
				.andExpect(jsonPath("$.data.pairs[0].pairId").value(pairId))
				.andExpect(jsonPath("$.data.pairs[*].reused", everyItem(is(true))));

		mockMvc.perform(get("/dev/play/sessions/{sid}", sessionId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.issuedPairs").value(3))
				.andExpect(jsonPath("$.data.queueLength").value(3))
				.andExpect(jsonPath("$.data.shownCount").value(6))
				.andExpect(jsonPath("$.data.ttlSeconds", greaterThanOrEqualTo(21_000)));

		// 1회 소비
		mockMvc.perform(post("/dev/play/sessions/{sid}/consume", sessionId).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content("{\"pairId\":\"" + pairId + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.result").value("CONSUMED"))
				.andExpect(jsonPath("$.data.donePairs").value(1));
		mockMvc.perform(post("/dev/play/sessions/{sid}/consume", sessionId).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content("{\"pairId\":\"" + pairId + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.result").value("PAIR_NOT_FOUND"))
				.andExpect(jsonPath("$.data.donePairs").value(1));

		// 소비한 자리만 새로 채운다
		mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.reusedCount").value(2))
				.andExpect(jsonPath("$.data.issuedCount").value(1));

		mockMvc.perform(get("/dev/play/sessions/{sid}/keys", sessionId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(6)))
				.andExpect(jsonPath("$.data[0].type").value("hash"))
				.andExpect(jsonPath("$.data[1].type").value("list"))
				.andExpect(jsonPath("$.data[2].type").value("set"));

		// 완료 후 차단
		mockMvc.perform(post("/dev/play/sessions/{sid}/complete", sessionId).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.result").value("COMPLETED"))
				.andExpect(jsonPath("$.data.status").value("COMPLETED"));
		mockMvc.perform(post("/dev/play/sessions/{sid}/complete", sessionId).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.result").value("ALREADY_COMPLETED"));
		mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_COMPLETED"));
		mockMvc.perform(get("/dev/play/sessions/{sid}", sessionId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.queueLength").value(0))
				.andExpect(jsonPath("$.data.ttlSeconds", lessThanOrEqualTo(600)));
	}

	@Test
	void stopsIssuingAtTarget() throws Exception {
		String sessionId = startSession("{\"userId\":99,\"styleTagId\":1,\"mode\":\"RECOMMENDED\",\"targetPairs\":2}");

		mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.issuedCount").value(2));
	}

	@Test
	void rejectsExpiredSessionAndTooFewCandidates() throws Exception {
		mockMvc.perform(get("/dev/play/sessions/{sid}/next", "no-such-session"))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_EXPIRED"));

		// 창작자 1의 작품을 빼고 RECENT 필터를 걸어도 8개 이상이라 통과. TOP은 상위 30%인 12개라 통과.
		startSession("{\"userId\":1,\"styleTagId\":1,\"mode\":\"TOP\",\"targetPairs\":null}");
	}

	@Test
	void reportsDrawDistributionWithoutTouchingRedis() throws Exception {
		mockMvc.perform(post("/dev/play/distribution").with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"sessions\":100,\"pairsPerSession\":10,\"seed\":7}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalPairs").value(1_000))
				.andExpect(jsonPath("$.data.bands.NEAR", greaterThanOrEqualTo(500)))
				.andExpect(jsonPath("$.data.bands.FAR", greaterThanOrEqualTo(50)));
	}

	private String startSession(String body) throws Exception {
		MvcResult result = mockMvc.perform(post("/dev/play/sessions").with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.issuedPairs").value(0))
				.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.sessionId");
	}
}
