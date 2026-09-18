package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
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
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * `GET /api/play/availability`, `/today`, `/demo`(api.md 2.1·2.2·2.7).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PlayAvailabilityApiTests {

	/**
	 * availability 가 "몇 장이 더 필요한지" 계산할 때 쓰는 최소 후보 수.
	 *
	 * ⚠️ 설정값이 아니다. PlayService.availability() 가 006994d 부터
	 *    aicc.evaluation.play.draw.min-candidates(기본 8) 대신 코드에 2 를 박아두고 있어
	 *    여기도 2 로 맞춘다.
	 *
	 * ⚠️ **start() 는 여전히 설정값(8)을 쓴다.** 두 API 의 기준이 서로 다르다는 뜻이고,
	 *    PlaySessionApiTests.reportsHowManyWorksAreMissingWhenTheStyleIsEmpty 가
	 *    requiredCount=8 을 단정하는 것이 그 증거다.
	 *    작품이 2~7장인 스타일은 목록에 "투표 가능"으로 뜨는데 계속 모드로 시작하면
	 *    409 NOT_ENOUGH_ARTWORKS 가 난다. 제품 결정이 필요한 사안이라 여기서는
	 *    테스트만 현재 동작에 맞춰 두고, 불일치는 주석으로 남긴다.
	 */
	private static final int MIN_CANDIDATES = 2;
	private static final int SEEDED_WORKS = 10;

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
		voterId = EvaluationFixtures.insertUser(jdbc, "bv-" + counter());
		styleWithWorks = EvaluationFixtures.styleTagId(jdbc, "style-1");
		emptyStyle = EvaluationFixtures.styleTagId(jdbc, "style-2");
		long existing = jdbc.sql("""
				SELECT COUNT(*) FROM artworks a
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false AND t.tag_id = :style
				""").param("style", styleWithWorks).query(Long.class).single();
		for (long index = existing; index < SEEDED_WORKS; index++) {
			long creator = EvaluationFixtures.insertUser(jdbc, "bc-" + counter() + "-" + index);
			creators.add(creator);
			EvaluationFixtures.insertActiveArtwork(jdbc, creator, styleWithWorks);
		}
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM rating_history WHERE vote_id IN (SELECT id FROM votes WHERE voter_id = :id)")
				.param("id", voterId).update();
		jdbc.sql("DELETE FROM votes WHERE voter_id = :id").param("id", voterId).update();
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
	void listsEveryActiveStyleWithItsCandidateCount() throws Exception {
		long activeStyles = jdbc.sql("SELECT COUNT(*) FROM tags WHERE category = 'STYLE' AND active = true")
				.query(Long.class).single();

		MvcResult result = mockMvc.perform(get("/api/play/availability").with(authentication(actor(voterId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize((int) activeStyles)))
				.andExpect(jsonPath("$.data[*].styleId", everyItem(startsWith(""))))
				.andReturn();

		String body = result.getResponse().getContentAsString();
		int withWorks = indexOfStyle(body, styleWithWorks);
		assertThat((int) JsonPath.read(body, "$.data[" + withWorks + "].workCount"))
				.isGreaterThanOrEqualTo(SEEDED_WORKS);
		assertThat((boolean) JsonPath.read(body, "$.data[" + withWorks + "].playable")).isTrue();
		assertThat((String) JsonPath.read(body, "$.data[" + withWorks + "].reason")).isNull();

		// maxPairs = floor(workCount / 2). 한 세션은 작품을 재노출하지 않는다(api.md 2.1 처리 3).
		int workCount = JsonPath.read(body, "$.data[" + withWorks + "].workCount");
		assertThat((int) JsonPath.read(body, "$.data[" + withWorks + "].maxPairs")).isEqualTo(workCount / 2);
		// displayName은 tags.display_name 그대로다.
		String expectedName = jdbc.sql("SELECT display_name FROM tags WHERE id = :id")
				.param("id", styleWithWorks).query(String.class).single();
		assertThat((String) JsonPath.read(body, "$.data[" + withWorks + "].displayName")).isEqualTo(expectedName);

		int empty = indexOfStyle(body, emptyStyle);
		assertThat((int) JsonPath.read(body, "$.data[" + empty + "].workCount")).isZero();
		assertThat((int) JsonPath.read(body, "$.data[" + empty + "].maxPairs")).isZero();
		assertThat((boolean) JsonPath.read(body, "$.data[" + empty + "].playable")).isFalse();
		assertThat((String) JsonPath.read(body, "$.data[" + empty + "].reason"))
				.isEqualTo("작품 " + MIN_CANDIDATES + "장이 더 필요합니다");
	}

	/** 본인 작품은 후보가 아니므로 창작자 본인에게는 0으로 보인다. */
	@Test
	void excludesTheRequestersOwnWorks() throws Exception {
		long soleCreator = creators.get(0);
		jdbc.sql("UPDATE artworks SET creator_id = :owner WHERE creator_id IN (:ids)")
				.param("owner", soleCreator).param("ids", creators).update();

		MvcResult result = mockMvc.perform(get("/api/play/availability").with(authentication(actor(soleCreator))))
				.andExpect(status().isOk())
				.andReturn();

		String body = result.getResponse().getContentAsString();
		int index = indexOfStyle(body, styleWithWorks);
		assertThat((int) JsonPath.read(body, "$.data[" + index + "].workCount")).isZero();
	}

	@Test
	void requiresAuthenticationForAvailability() throws Exception {
		mockMvc.perform(get("/api/play/availability"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void countsTodaysVotesOnly() throws Exception {
		mockMvc.perform(get("/api/play/today").with(authentication(actor(voterId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(0))
				.andExpect(jsonPath("$.data.tokensEarned").value(0))
				.andExpect(jsonPath("$.data.dailyRewardCap").value(0))
				.andExpect(jsonPath("$.data.limitReached").value(false));

		recordOnePick();

		mockMvc.perform(get("/api/play/today").with(authentication(actor(voterId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(1));

		// 어제 찍힌 투표는 오늘 수에 들어가지 않는다.
		jdbc.sql("UPDATE votes SET voted_at = voted_at - INTERVAL '2 days' WHERE voter_id = :id")
				.param("id", voterId).update();

		mockMvc.perform(get("/api/play/today").with(authentication(actor(voterId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(0));
	}

	/**
	 * 날짜 경계는 KST 자정이다(체인 스펙 6-4). UTC로 세면 KST 00:00~09:00 사이의 투표가 전날로 밀린다.
	 * 그 구간에 투표 하나를 놓아 경계를 직접 찌른다.
	 */
	@Test
	void countsFromKoreanMidnightNotUtc() throws Exception {
		recordOnePick();
		ZoneId kst = ZoneId.of("Asia/Seoul");
		ZonedDateTime justAfterKstMidnight = ZonedDateTime.now(kst).toLocalDate().atStartOfDay(kst).plusMinutes(30);

		jdbc.sql("UPDATE votes SET voted_at = :at WHERE voter_id = :id")
				.param("at", java.sql.Timestamp.from(justAfterKstMidnight.toInstant()))
				.param("id", voterId).update();

		// UTC 기준이면 이 시각은 아직 어제라 0으로 세어진다.
		mockMvc.perform(get("/api/play/today").with(authentication(actor(voterId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(1));

		// KST 자정 직전은 어제다.
		jdbc.sql("UPDATE votes SET voted_at = :at WHERE voter_id = :id")
				.param("at", java.sql.Timestamp.from(justAfterKstMidnight.minusHours(1).toInstant()))
				.param("id", voterId).update();

		mockMvc.perform(get("/api/play/today").with(authentication(actor(voterId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(0));
	}

	@Test
	void servesDemoPairsWithoutAuthenticationAndWithoutWritingAnything() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/play/demo"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairs", hasSize(greaterThanOrEqualTo(1))))
				.andExpect(jsonPath("$.data.pairs[*].pairId", everyItem(startsWith("demo-"))))
				.andExpect(jsonPath("$.data.pairs[0].a.mediumUrl", startsWith("http")))
				.andExpect(jsonPath("$.data.pairs[0].a.creatorId").doesNotExist())
				.andExpect(jsonPath("$.data.pairs[0].a.rating").doesNotExist())
				.andReturn();

		// 체험은 세션도 Vote도 만들지 않는다. 다른 테스트의 잔여 행과 섞이지 않게 이 테스트의 사용자로 좁힌다.
		assertThat(voteCount()).isZero();
		assertThat(jdbc.sql("SELECT COUNT(*) FROM play_sessions WHERE user_id = :id")
				.param("id", voterId).query(Long.class).single()).isZero();

		// 체험 Pair를 제출하면 만료가 아니라 잘못된 선택이다(api.md 2.5).
		String body = result.getResponse().getContentAsString();
		String pairId = JsonPath.read(body, "$.data.pairs[0].pairId");
		String winner = JsonPath.read(body, "$.data.pairs[0].a.workId");
		mockMvc.perform(post("/api/play/{sid}/pick", "00000000-0000-0000-0000-000000000000")
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"pairId\": \"" + pairId + "\", \"winnerId\": \"" + winner
							+ "\", \"elapsedMs\": 2140}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_PAIR_SELECTION"));
	}

	/** 투표 한 건을 실제 경로로 저장한다. today 집계가 votes를 본다는 것을 보이기 위함이다. */
	private void recordOnePick() throws Exception {
		List<Long> works = jdbc.sql("""
				SELECT a.id FROM artworks a
				JOIN artwork_tags t ON t.artwork_id = a.id AND t.primary_style = true
				WHERE a.status = 'ACTIVE' AND a.hidden = false AND t.tag_id = :style
				ORDER BY a.id LIMIT 2
				""").param("style", styleWithWorks).query(Long.class).list();

		PlaySessionState state = PlaySessionState.start(
				voterId, styleWithWorks, PlayMode.RECOMMENDED, 10, Instant.parse("2026-09-16T01:00:00Z"));
		sessionStore.create(state);
		List<IssuedPair> issued = sessionStore
				.issue(state.sessionId(),
						List.of(new DrawnPair(works.get(0), works.get(1), false, GapBand.NEAR, 0)))
				.issued();

		mockMvc.perform(post("/api/play/{sid}/pick", state.sessionId())
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"pairId\": \"" + issued.get(0).pairId() + "\", \"winnerId\": \"" + works.get(0)
							+ "\", \"elapsedMs\": 2140}"))
				.andExpect(status().isOk());
	}

	private int indexOfStyle(String body, long styleTagId) {
		List<String> ids = JsonPath.read(body, "$.data[*].styleId");
		int index = ids.indexOf(String.valueOf(styleTagId));
		assertThat(index).as("styleId %s in %s", styleTagId, ids).isNotNegative();
		return index;
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private long voteCount() {
		return jdbc.sql("SELECT COUNT(*) FROM votes WHERE voter_id = :id").param("id", voterId)
				.query(Long.class).single();
	}

	private static long counter() {
		return System.nanoTime() % 100_000;
	}
}
