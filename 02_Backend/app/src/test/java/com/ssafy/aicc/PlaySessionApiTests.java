package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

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
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * `POST /api/play/start`와 `GET /api/play/{sid}/next`의 HTTP 계약(api.md 2.3·2.4).
 * 블라인드 응답에 창작자·Rating이 없는지, 새로고침 복원이 같은 Pair를 주는지가 핵심이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PlaySessionApiTests {

	/** 한 세션은 작품을 다시 보여주지 않는다. 10쌍을 채우려면 서로 다른 작품 20개가 필요하다. */
	private static final int SEEDED_WORKS = 20;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private PlaySessionStore sessionStore;

	@Autowired
	private JdbcClient jdbc;

	private long voterId;
	private long styleWithWorks;
	private long emptyStyle;
	private final List<Long> creators = new ArrayList<>();

	@BeforeEach
	void seed() {
		voterId = EvaluationFixtures.insertUser(jdbc, "sv-" + counter());
		styleWithWorks = EvaluationFixtures.styleTagId(jdbc, "style-1");
		emptyStyle = EvaluationFixtures.styleTagId(jdbc, "style-2");
		long existing = jdbc.sql("""
				SELECT COUNT(*) FROM artworks a
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false AND t.tag_id = :style
				""").param("style", styleWithWorks).query(Long.class).single();
		for (long index = existing; index < SEEDED_WORKS; index++) {
			long creator = EvaluationFixtures.insertUser(jdbc, "sc-" + counter() + "-" + index);
			creators.add(creator);
			EvaluationFixtures.insertActiveArtwork(jdbc, creator, styleWithWorks);
		}
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", voterId).update();
		if (!creators.isEmpty()) {
			jdbc.sql("""
					DELETE FROM artwork_ratings WHERE artwork_id IN (
						SELECT id FROM artworks WHERE creator_id IN (:ids)
					)
					""").param("ids", creators).update();
			jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:ids)").param("ids", creators).update();
			jdbc.sql("DELETE FROM users WHERE id IN (:ids)").param("ids", creators).update();
			creators.clear();
		}
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", voterId).update();
	}

	@Test
	void startsASessionWithoutTouchingTheDatabase() throws Exception {
		mockMvc.perform(start(styleWithWorks, "RECOMMENDED", "10"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.sessionId").isString())
				.andExpect(jsonPath("$.data.styleId").value(String.valueOf(styleWithWorks)))
				.andExpect(jsonPath("$.data.mode").value("RECOMMENDED"))
				.andExpect(jsonPath("$.data.targetPairs").value(10))
				.andExpect(jsonPath("$.data.donePairs").value(0));

		// 미투표 상태에서는 DB 행이 생기지 않는다(README 10절 검증 항목).
		assertThat(sessionRowCount()).isZero();
	}

	@Test
	void startsAnEndlessSessionWhenTargetPairsIsAbsent() throws Exception {
		mockMvc.perform(post("/api/play/start")
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"styleId\": \"" + styleWithWorks + "\", \"mode\": \"RECOMMENDED\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.targetPairs").doesNotExist());
	}

	@Test
	void rejectsAStyleThatDoesNotExist() throws Exception {
		long missing = jdbc.sql("SELECT MAX(id) + 1000 FROM tags").query(Long.class).single();

		mockMvc.perform(start(missing, "RECOMMENDED", "10"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("STYLE_NOT_FOUND"));
	}

	/** 계속 모드에는 목표가 없으므로 최소 후보 수(8)만 요구한다. */
	@Test
	void reportsHowManyWorksAreMissingWhenTheStyleIsEmpty() throws Exception {
		mockMvc.perform(post("/api/play/start")
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"styleId\": \"" + emptyStyle + "\", \"mode\": \"RECOMMENDED\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NOT_ENOUGH_ARTWORKS"))
				.andExpect(jsonPath("$.details.styleTagId").value(String.valueOf(emptyStyle)))
				.andExpect(jsonPath("$.details.currentCount").value(0))
				.andExpect(jsonPath("$.details.requiredCount").value(8));
	}

	/** 작품 20개로는 20쌍을 만들 수 없다. 시작 시점에 끊어야 중간에 후보가 마르지 않는다. */
	@Test
	void rejectsATargetThatNeedsMoreWorksThanTheStyleHas() throws Exception {
		mockMvc.perform(start(styleWithWorks, "RECOMMENDED", "20"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NOT_ENOUGH_ARTWORKS"))
				.andExpect(jsonPath("$.details.requiredCount").value(40));
	}

	/** 본인 작품은 후보에서 빠진다. 창작자 본인이 시작하면 후보가 모자란다. */
	@Test
	void excludesTheRequestersOwnWorksFromTheCandidateCount() throws Exception {
		long soleCreator = creators.get(0);
		jdbc.sql("UPDATE artworks SET creator_id = :owner WHERE creator_id IN (:ids)")
				.param("owner", soleCreator).param("ids", creators).update();

		mockMvc.perform(post("/api/play/start")
					.with(authentication(actor(soleCreator)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"styleId\": \"" + styleWithWorks + "\", \"mode\": \"RECOMMENDED\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NOT_ENOUGH_ARTWORKS"));
	}

	/**
	 * targetPairs 의 경계를 지킨다.
	 *
	 * 006994d 이전에는 10 또는 20 만 허용했고(@AssertTrue), 이 테스트는 7 이 거부되는지를 봤다.
	 * 지금은 @Min(1) @Max(20) 로 바뀌어 7 이 유효하다. 규칙이 바뀌었다고 테스트를 지우면
	 * 상한·하한이 풀려도 아무도 모르게 되므로, 새 경계 바깥을 검사하도록 옮긴다.
	 *
	 * 위쪽은 요구 후보 수(targetPairs * 2)가 커져 409 로 새어 나가지 않도록 21 을 쓴다.
	 * 20 은 유효한 값이라 rejectsATargetThatNeedsMoreWorksThanTheStyleHas 가 따로 본다.
	 */
	@Test
	void rejectsATargetOutOfRange() throws Exception {
		mockMvc.perform(start(styleWithWorks, "RECOMMENDED", "21"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		mockMvc.perform(start(styleWithWorks, "RECOMMENDED", "0"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	/** long 범위를 넘는 19자리 ID. 형식 검증만 하고 파싱하면 NumberFormatException이 500으로 새어 나간다. */
	@Test
	void rejectsAStyleIdThatOverflowsLong() throws Exception {
		mockMvc.perform(post("/api/play/start")
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"styleId\": \"9999999999999999999\", \"mode\": \"RECOMMENDED\", "
							+ "\"targetPairs\": 10}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void rejectsAnUnknownMode() throws Exception {
		mockMvc.perform(start(styleWithWorks, "SHUFFLE", "10"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void requiresAuthenticationToStart() throws Exception {
		mockMvc.perform(post("/api/play/start")
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(startBody(styleWithWorks, "RECOMMENDED", "10")))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void servesBlindPairsAndRestoresTheSameOnesOnRefresh() throws Exception {
		String sessionId = startedSessionId();

		MvcResult first = mockMvc.perform(next(sessionId, 3))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(3)))
				.andExpect(jsonPath("$.data.pairs[*].a.mediumUrl", everyItem(startsWith("http"))))
				.andExpect(jsonPath("$.data.pairs[0].a.workId").isString())
				.andExpect(jsonPath("$.data.pairs[0].a.width").value(1024))
				// 블라인드 규칙: 이 네 필드 외에는 없다.
				.andExpect(jsonPath("$.data.pairs[0].a.creatorId").doesNotExist())
				.andExpect(jsonPath("$.data.pairs[0].a.creatorNickname").doesNotExist())
				.andExpect(jsonPath("$.data.pairs[0].a.ratingPoints").doesNotExist())
				.andExpect(jsonPath("$.data.pairs[0].a.rating").doesNotExist())
				.andExpect(jsonPath("$.data.pairs[0].band").doesNotExist())
				.andExpect(jsonPath("$.data.pairs[0].goldStandard").doesNotExist())
				.andReturn();

		List<String> pairIds = JsonPath.read(first.getResponse().getContentAsString(), "$.data.pairs[*].pairId");

		mockMvc.perform(next(sessionId, 3))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs[*].pairId").value(pairIds));
	}

	/** 상한은 `aicc.evaluation.play.max-prefetch`가 정본이다. 거절하지 않고 잘라서 응답한다. */
	@Test
	void clampsTheRequestedCountToTheConfiguredPrefetch() throws Exception {
		String sessionId = startedSessionId();

		mockMvc.perform(next(sessionId, 50))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(3)));

		mockMvc.perform(next(sessionId, 0))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(1)));
	}

	@Test
	void neverRepeatsAWorkWithinASession() throws Exception {
		String sessionId = startedSessionId();

		MvcResult result = mockMvc.perform(next(sessionId, 3)).andExpect(status().isOk()).andReturn();

		List<String> shown = JsonPath.read(result.getResponse().getContentAsString(),
				"$.data.pairs[*]['a','b'].workId");
		assertThat(shown).hasSize(6).doesNotHaveDuplicates();
	}

	@Test
	void reportsAMissingSessionAsExpired() throws Exception {
		mockMvc.perform(next("00000000-0000-0000-0000-000000000000", 3))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_EXPIRED"));
	}

	/**
	 * 경로가 Redis 키에 그대로 들어가므로 `{sid}:queue`를 넣으면 Hash 연산이 LIST 키에 걸려
	 * WRONGTYPE이 500으로 샜다. 형식 검증으로 막는다.
	 */
	@Test
	void rejectsASessionIdThatIsNotAUuid() throws Exception {
		String sessionId = startedSessionId();
		mockMvc.perform(next(sessionId, 1)).andExpect(status().isOk());

		for (String forged : List.of(sessionId + ":queue", sessionId + ":shown", "not-a-uuid")) {
			mockMvc.perform(next(forged, 3))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
	}

	/**
	 * 발급 뒤 작품이 숨겨지면 그 Pair는 보여 줄 수 없다. 빼기만 하면 큐 앞에 남아 계속 걸러지고,
	 * `count=1`이면 세션이 영구히 빈 응답이 된다. 버리고 새로 뽑아야 한다.
	 */
	@Test
	void refillsWhenAnIssuedPairBecomesUnviewable() throws Exception {
		String sessionId = startedSessionId();
		MvcResult first = mockMvc.perform(next(sessionId, 1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(1)))
				.andReturn();
		String stalePairId = JsonPath.read(first.getResponse().getContentAsString(), "$.data.pairs[0].pairId");
		String hiddenWork = JsonPath.read(first.getResponse().getContentAsString(), "$.data.pairs[0].a.workId");

		jdbc.sql("UPDATE artworks SET hidden = true, hidden_at = CURRENT_TIMESTAMP WHERE id = :id")
				.param("id", Long.parseLong(hiddenWork)).update();

		MvcResult second = mockMvc.perform(next(sessionId, 1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(1)))
				.andReturn();
		String replacement = JsonPath.read(second.getResponse().getContentAsString(), "$.data.pairs[0].pairId");
		assertThat(replacement).isNotEqualTo(stalePairId);

		// 버린 Pair는 제출도 되지 않는다.
		mockMvc.perform(post("/api/play/{sid}/pick", sessionId)
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"pairId\": \"" + stalePairId + "\", \"winnerId\": \"" + hiddenWork
							+ "\", \"elapsedMs\": 1000}"))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("PAIR_EXPIRED"));
	}

	@Test
	void reportsACompletedSessionAsConflict() throws Exception {
		String sessionId = startedSessionId();
		sessionStore.complete(sessionId);

		mockMvc.perform(next(sessionId, 3))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_COMPLETED"));
	}

	@Test
	void forbidsReadingAnotherUsersSession() throws Exception {
		String sessionId = startedSessionId();
		long intruder = EvaluationFixtures.insertUser(jdbc, "sx-" + counter());

		mockMvc.perform(get("/api/play/{sid}/next", sessionId)
					.with(authentication(actor(intruder)))
					.param("count", "3"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", intruder).update();
	}

	private String startedSessionId() throws Exception {
		MvcResult result = mockMvc.perform(start(styleWithWorks, "RECOMMENDED", "10"))
				.andExpect(status().isOk())
				.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.sessionId");
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder start(
			long styleId, String mode, String targetPairs) {
		return post("/api/play/start")
				.with(authentication(actor(voterId)))
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(startBody(styleId, mode, targetPairs));
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder next(
			String sessionId, int count) {
		return get("/api/play/{sid}/next", sessionId)
				.with(authentication(actor(voterId)))
				.param("count", Integer.toString(count));
	}

	private static String startBody(long styleId, String mode, String targetPairs) {
		return "{\"styleId\": \"" + styleId + "\", \"mode\": \"" + mode
				+ "\", \"targetPairs\": " + targetPairs + "}";
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private long sessionRowCount() {
		return jdbc.sql("SELECT COUNT(*) FROM play_sessions WHERE user_id = :id").param("id", voterId)
				.query(Long.class).single();
	}

	private static long counter() {
		return System.nanoTime() % 100_000;
	}
}
