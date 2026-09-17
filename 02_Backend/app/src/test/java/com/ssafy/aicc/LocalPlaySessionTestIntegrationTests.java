package com.ssafy.aicc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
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

	/** 투표자는 매번 새로 만든다. votes.voter_id FK가 실제 사용자를 요구한다. */
	private long voterId;
	private static final int SEEDED_WORKS = 10;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long style1;
	private long style2;

	@BeforeEach
	void seedPublicWorks() {
		voterId = EvaluationFixtures.insertUser(jdbc, "seed-voter");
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
		jdbc.sql("DELETE FROM rating_history WHERE vote_id IN (SELECT id FROM votes WHERE voter_id = :id)")
				.param("id", voterId).update();
		jdbc.sql("DELETE FROM votes WHERE voter_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", voterId).update();
		jdbc.sql("""
				DELETE FROM artwork_ratings WHERE artwork_id IN (
					SELECT id FROM artworks WHERE creator_id IN (SELECT id FROM users WHERE nickname LIKE 'seed-%')
				)
				""").update();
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

		// 선택 제출: 실제 Vote가 저장되고 양쪽 Rating이 갱신된다
		String pickBody = "{\"userId\":" + voterId + ",\"pairId\":\"" + pairId
				+ "\",\"winnerId\":" + leftWork + ",\"elapsedMs\":2140}";
		mockMvc.perform(post("/dev/play/sessions/{sid}/pick", sessionId).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(pickBody))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.idempotent").value(false))
				.andExpect(jsonPath("$.data.donePairs").value(1))
				.andExpect(jsonPath("$.data.winner.workId").value(leftWork))
				.andExpect(jsonPath("$.data.winner.outcome").value("WIN"))
				.andExpect(jsonPath("$.data.winner.deltaMilli").value(16_000))
				.andExpect(jsonPath("$.data.loser.workId").value(rightWork))
				.andExpect(jsonPath("$.data.loser.deltaMilli").value(-16_000));
		// 같은 Pair 재제출은 새 투표를 만들지 않는다
		mockMvc.perform(post("/dev/play/sessions/{sid}/pick", sessionId).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(pickBody))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.idempotent").value(true))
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

		// 완료는 업무 finish와 같은 경로를 태우므로 Redis뿐 아니라 DB 행까지 갱신돼야 한다.
		mockMvc.perform(completeRequest(sessionId, voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.redisStatus").value("COMPLETED"))
				.andExpect(jsonPath("$.data.pairsDone").value(1))
				.andExpect(jsonPath("$.data.db.status").value("COMPLETED"))
				.andExpect(jsonPath("$.data.db.completedPairs").value(1))
				.andExpect(jsonPath("$.data.db.finishedAt", not(is((Object) null))))
				.andExpect(jsonPath("$.data.db.rewardClaimId", not(is((Object) null))))
				// 고른 작품이 공개된다. 경기 1회짜리는 측정 중이라 점수가 null이다.
				.andExpect(jsonPath("$.data.picked", hasSize(1)))
				.andExpect(jsonPath("$.data.picked[0].workId").value(leftWork))
				.andExpect(jsonPath("$.data.picked[0].rating").doesNotExist());

		// DB에 직접 확인한다. 페이지 응답만 믿지 않는다.
		org.assertj.core.api.Assertions.assertThat(
				jdbc.sql("SELECT status FROM play_sessions WHERE session_key = :k")
						.param("k", sessionId).query(String.class).single())
				.isEqualTo("COMPLETED");

		// 재요청은 멱등이다. 보상 멱등키가 새로 발급되지 않는다.
		Long claimId = jdbc.sql("SELECT reward_claim_id FROM play_sessions WHERE session_key = :k")
				.param("k", sessionId).query(Long.class).single();
		mockMvc.perform(completeRequest(sessionId, voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.db.status").value("COMPLETED"))
				.andExpect(jsonPath("$.data.db.rewardClaimId").value(String.valueOf(claimId)));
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
					.content("{\"userId\":" + voterId + ",\"styleTagId\":" + style2 + ",\"mode\":\"RECOMMENDED\",\"targetPairs\":10}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NOT_ENOUGH_ARTWORKS"));
	}

	@Test
	void rejectsElapsedTimeOutsideTheAllowedRange() throws Exception {
		String sessionId = startSession(style1, 10);
		MvcResult issued = mockMvc.perform(get("/dev/play/sessions/{sid}/next", sessionId).param("count", "1"))
				.andExpect(status().isOk())
				.andReturn();
		String pairId = JsonPath.read(issued.getResponse().getContentAsString(), "$.data.pairs[0].pairId");
		String winner = JsonPath.read(issued.getResponse().getContentAsString(), "$.data.pairs[0].a.workId");

		mockMvc.perform(post("/dev/play/sessions/{sid}/pick", sessionId).with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"userId\":" + voterId + ",\"pairId\":\"" + pairId
							+ "\",\"winnerId\":" + winner + ",\"elapsedMs\":600001}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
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

	@Test
	void listsUsersThatCanBeUsedAsVoters() throws Exception {
		mockMvc.perform(get("/dev/play/voters"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(greaterThanOrEqualTo(1))))
				.andExpect(jsonPath("$.data[*].userId", hasItem(Long.toString(voterId))))
				.andExpect(jsonPath("$.data[*].nickname", hasItem("seed-voter")));
	}

	/** 페이지 기본값이 없는 사용자면 pick 단계에서 FK 위반 500이 났다. 세션 생성 시점에 404로 끊는다. */
	@Test
	void rejectsASessionStartForAUserThatDoesNotExist() throws Exception {
		long missing = jdbc.sql("SELECT COALESCE(MAX(id), 0) + 1000 FROM users").query(Long.class).single();
		mockMvc.perform(post("/dev/play/sessions").with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"userId\":" + missing + ",\"styleTagId\":" + style1
							+ ",\"mode\":\"RECOMMENDED\",\"targetPairs\":10}"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
				.andExpect(jsonPath("$.message", containsString("/dev/play/voters")));
	}

	/** pick이 0건인 세션은 DB 행이 없어 완료해도 행이 생기지 않는다. 설계상 정상이다. */
	@Test
	void completesASessionWithoutAnyPickAndLeavesNoRow() throws Exception {
		String sessionId = startSession(style1, 10);

		mockMvc.perform(completeRequest(sessionId, voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.redisStatus").value("COMPLETED"))
				.andExpect(jsonPath("$.data.pairsDone").value(0))
				.andExpect(jsonPath("$.data.db").doesNotExist())
				.andExpect(jsonPath("$.data.withheldReason").doesNotExist());

		org.assertj.core.api.Assertions.assertThat(
				jdbc.sql("SELECT COUNT(*) FROM play_sessions WHERE session_key = :k")
						.param("k", sessionId).query(Long.class).single())
				.isZero();
	}

	@Test
	void forbidsCompletingAnotherUsersSession() throws Exception {
		String sessionId = startSession(style1, 10);
		long intruder = EvaluationFixtures.insertUser(jdbc, "seed-x");

		mockMvc.perform(completeRequest(sessionId, intruder))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder completeRequest(
			String sessionId, long userId) {
		return post("/dev/play/sessions/{sid}/complete", sessionId).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"userId\":" + userId + "}");
	}

	private String startSession(long styleTagId, int targetPairs) throws Exception {
		MvcResult result = mockMvc.perform(post("/dev/play/sessions").with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"userId\":" + voterId + ",\"styleTagId\":" + styleTagId
							+ ",\"mode\":\"RECOMMENDED\",\"targetPairs\":" + targetPairs + "}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.issuedPairs").value(0))
				.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.sessionId");
	}
}
