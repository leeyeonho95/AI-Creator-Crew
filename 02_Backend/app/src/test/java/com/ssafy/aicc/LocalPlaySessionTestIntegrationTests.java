package com.ssafy.aicc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

/**
 * local 프로필 전용 Play Session 검증 도구(`/dev/play-test`)가 실제 DB 작품과 Redis 저장소로 흐름을 통과하는지 확인한다.
 * 작품은 style-1에 10개를 시드하고, style-2는 비워 두어 후보 부족 오류를 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LocalPlaySessionTestIntegrationTests {

	private static final long VOTER_ID = 990_001L;
	private static final int SEEDED_WORKS = 10;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long style1;
	private long style2;

	@BeforeEach
	void seedPublicWorks() {
		style1 = EvaluationFixtures.styleTagId(jdbc, "style-1");
		style2 = EvaluationFixtures.styleTagId(jdbc, "style-2");
		long existing = jdbc.sql("""
				SELECT COUNT(*) FROM artworks a
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false AND t.tag_id = :style
				""").param("style", style1).query(Long.class).single();
		for (long index = existing; index < SEEDED_WORKS; index++) {
			long creator = EvaluationFixtures.insertUser(jdbc, "seed-" + index);
			EvaluationFixtures.insertActiveArtwork(jdbc, creator, style1);
		}
	}

	/** 트랜잭션 없이 시드한 행을 지운다. 남겨 두면 다른 테스트의 users 정리가 artworks FK에 막힌다. */
	@AfterEach
	void removeSeededWorks() {
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (SELECT id FROM users WHERE nickname LIKE 'seed-%')").update();
		jdbc.sql("DELETE FROM users WHERE nickname LIKE 'seed-%'").update();
	}

	@Test
	void servesLocalTestPageWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/dev/play-test"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
				.andExpect(content().string(containsString("Play Session 로컬 검증")));
	}

	@Test
	void listsRealCandidatesWithImageUrls() throws Exception {
		mockMvc.perform(get("/dev/play/candidates").param("styleTagId", Long.toString(style1)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(greaterThanOrEqualTo(SEEDED_WORKS))))
				.andExpect(jsonPath("$.data[0].ratingPoints").value(1000))
				.andExpect(jsonPath("$.data[0].matchCount").value(0))
				.andExpect(jsonPath("$.data[0].creatorNickname", startsWith("seed-")))
				.andExpect(jsonPath("$.data[0].mediumUrl", startsWith("http")));
	}

	@Test
	void walksThroughStartNextConsumeAndComplete() throws Exception {
		String sessionId = startSession(style1, 10);

		MvcResult first = mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(3)))
				.andExpect(jsonPath("$.data.reusedCount").value(0))
				.andExpect(jsonPath("$.data.issuedCount").value(3))
				.andExpect(jsonPath("$.data.issueStatus").value("ISSUED"))
				.andExpect(jsonPath("$.data.pairs[*].reused", everyItem(is(false))))
				.andExpect(jsonPath("$.data.pairs[0].a.mediumUrl", startsWith("http")))
				.andExpect(jsonPath("$.data.pairs[0].b.mediumUrl", startsWith("http")))
				.andExpect(jsonPath("$.data.pairs[0].a.creatorNickname", not(is((Object) null))))
				.andReturn();
		String body = first.getResponse().getContentAsString();
		String pairId = JsonPath.read(body, "$.data.pairs[0].pairId");
		String leftWork = JsonPath.read(body, "$.data.pairs[0].a.workId");
		String rightWork = JsonPath.read(body, "$.data.pairs[0].b.workId");
		org.assertj.core.api.Assertions.assertThat(leftWork).isNotEqualTo(rightWork);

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
		String sessionId = startSession(style1, 2);

		mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.issuedCount").value(2));
	}

	@Test
	void rejectsExpiredSessionAndStyleWithTooFewWorks() throws Exception {
		mockMvc.perform(get("/dev/play/sessions/{sid}/next", "no-such-session"))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_EXPIRED"));

		mockMvc.perform(post("/dev/play/sessions").with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"userId\":" + VOTER_ID + ",\"styleTagId\":" + style2 + ",\"mode\":\"RECOMMENDED\",\"targetPairs\":10}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NOT_ENOUGH_ARTWORKS"));
	}

	@Test
	void reportsDrawDistributionFromRealCandidates() throws Exception {
		mockMvc.perform(post("/dev/play/distribution").with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"styleTagId\":" + style1 + ",\"sessions\":50,\"pairsPerSession\":5,\"seed\":7}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.candidateCount", greaterThanOrEqualTo(SEEDED_WORKS)))
				.andExpect(jsonPath("$.data.totalPairs").value(250));
	}

	private String startSession(long styleTagId, int targetPairs) throws Exception {
		MvcResult result = mockMvc.perform(post("/dev/play/sessions").with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"userId\":" + VOTER_ID + ",\"styleTagId\":" + styleTagId
							+ ",\"mode\":\"RECOMMENDED\",\"targetPairs\":" + targetPairs + "}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.issuedPairs").value(0))
				.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.sessionId");
	}
}
