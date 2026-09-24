package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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

/**
 * 안목 게임 API 를 실제 요청으로 확인한다. SC-09
 *
 * <p>모듈 단위 테스트가 규칙(난이도·커서·채점)을 이미 덮으므로 여기서는 <b>단위 테스트로는 못
 * 보는 것</b>에 무게를 둔다 — SQL 이 후보를 제대로 골라 오는가, 정답이 JSON 에 새지 않는가,
 * 인증과 CSRF 가 걸리는가.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class GameApiTests {

	private static final AtomicLong SEQUENCE = new AtomicLong(700_000L);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private final ObjectMapper json = new ObjectMapper();

	private long meId;
	private long creatorId;
	private long styleTagId;
	private final List<Long> artworks = new ArrayList<>();

	/** 작품 주인과 게임을 하는 사람은 다른 사람이다 — 자기 작품은 후보에서 빠진다. */
	@BeforeEach
	void seed() {
		// 닉네임은 2~12자다(ck_users_nickname_length). 순번을 붙이면 금방 넘는다
		long seq = SEQUENCE.incrementAndGet();
		meId = EvaluationFixtures.insertUser(jdbc, "gm" + seq);
		creatorId = EvaluationFixtures.insertUser(jdbc, "ga" + seq);
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-5");

		// 1000 대 1700 = 700 점 차. 쉬움(보상 2)이 나와야 한다
		artworks.add(rated(1_000_000L));
		artworks.add(rated(1_700_000L));
	}

	private long rated(long ratingMilli) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, artworkId, ratingMilli, 10, 10);
		return artworkId;
	}

	/**
	 * 외래키 순서대로 치운다. 남기면 다음 테스트의 후보에 섞여 판이 달라진다.
	 *
	 * <p><b>game_sessions 를 먼저 지운다.</b> 판이 끝나면 한 줄이 남는데, 그 줄이
	 * {@code fk_game_sessions_user}(ON DELETE RESTRICT)로 사용자 삭제를 막는다. 안 치우면
	 * 내 테스트만 죽는 게 아니라 <b>사용자를 지우는 다른 테스트가 같이 죽는다.</b>
	 * 테스트 DB 를 JVM 하나가 공유한다.
	 */
	@AfterEach
	void clean() {
		jdbc.sql("DELETE FROM game_sessions WHERE user_id IN (:me, :author)")
				.param("me", meId)
				.param("author", creatorId)
				.update();
		for (Long artworkId : artworks) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id = :id").param("id", artworkId).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id = :id").param("id", artworkId).update();
			jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", artworkId).update();
		}
		artworks.clear();
		jdbc.sql("DELETE FROM users WHERE id IN (:me, :author)")
				.param("me", meId)
				.param("author", creatorId)
				.update();
	}

	private UsernamePasswordAuthenticationToken actor(long userId) {
		return new UsernamePasswordAuthenticationToken(
				new TestPrincipal(userId),
				null,
				List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private String startGame(long userId) throws Exception {
		String body = mockMvc.perform(post("/api/game/rating/start")
						.with(authentication(actor(userId)))
						.with(csrf()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		return json.readTree(body).path("data").path("gameId").asText();
	}

	/* ── 한 판이 끝까지 돈다 ──────────────────────────────── */

	@Test
	void 판을_열고_문제를_받고_채점한다() throws Exception {
		String gameId = startGame(meId);
		assertThat(gameId).isNotBlank();

		String quizBody = mockMvc.perform(get("/api/game/rating/{gameId}/quiz", gameId)
						.with(authentication(actor(meId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.index").value(1))
				.andExpect(jsonPath("$.data.difficulty").value("easy"))
				.andExpect(jsonPath("$.data.reward").value(2))
				.andExpect(jsonPath("$.data.works.length()").value(2))
				.andReturn()
				.getResponse()
				.getContentAsString();

		// 레이팅이 높은 쪽이 정답이다
		long higher = artworks.get(1);
		mockMvc.perform(post("/api/game/rating/{gameId}/answer", gameId)
						.with(authentication(actor(meId)))
						.with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"workId\":\"" + higher + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.correct").value(true))
				.andExpect(jsonPath("$.data.winnerId").value(String.valueOf(higher)))
				.andExpect(jsonPath("$.data.gap").value(700))
				.andExpect(jsonPath("$.data.earned").value(2))
				.andExpect(jsonPath("$.data.done").value(true))
				// 채점 점수(earned·totalEarned)와 실제 토큰 지급(reward)은 따로 나간다(결정 #33). 체인 미연동이라 지급은 없다
				.andExpect(jsonPath("$.data.totalEarned").value(2))
				.andExpect(jsonPath("$.data.reward.tokensEarned").value(0))
				.andExpect(jsonPath("$.data.reward.withheldReason").value("REWARD_NOT_CONNECTED"));

		assertThat(quizBody).contains("mediumUrl");
	}

	/* ── 정답이 새지 않는다 ───────────────────────────────── */

	@Test
	void 문제_응답에_정답이_들어있지_않다() throws Exception {
		String gameId = startGame(meId);

		String body = mockMvc.perform(get("/api/game/rating/{gameId}/quiz", gameId)
						.with(authentication(actor(meId))))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();

		JsonNode data = json.readTree(body).path("data");
		assertThat(data.has("winnerId")).isFalse();
		assertThat(data.has("answerArtworkId")).isFalse();
		assertThat(data.has("ratings")).isFalse();
		// 점수차도 주면 안 된다 — 두 레이팅을 몰라도 어느 쪽이 높은지는 못 맞히지만,
		// 다음 문제의 난이도를 미리 읽는 단서가 된다
		assertThat(data.has("gap")).isFalse();
		assertThat(body).doesNotContain("answer");
	}

	/* ── 남의 판·비로그인 ─────────────────────────────────── */

	@Test
	void 남의_판은_못_연다() throws Exception {
		String gameId = startGame(meId);

		mockMvc.perform(get("/api/game/rating/{gameId}/quiz", gameId)
						.with(authentication(actor(creatorId))))
				.andExpect(status().isForbidden());
	}

	@Test
	void 비로그인은_판을_못_연다() throws Exception {
		mockMvc.perform(post("/api/game/rating/start").with(csrf()))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void CSRF_토큰이_없으면_막힌다() throws Exception {
		mockMvc.perform(post("/api/game/rating/start").with(authentication(actor(meId))))
				.andExpect(status().isForbidden());
	}

	/* ── 경로 검증 ────────────────────────────────────────── */

	@Test
	void 알_수_없는_게임_종류는_막는다() throws Exception {
		mockMvc.perform(post("/api/game/poker/start")
						.with(authentication(actor(meId)))
						.with(csrf()))
				.andExpect(status().isBadRequest());
	}

	@Test
	void 판_식별자가_UUID_가_아니면_막는다() throws Exception {
		mockMvc.perform(get("/api/game/rating/{gameId}/quiz", "not-a-uuid")
						.with(authentication(actor(meId))))
				.andExpect(status().isBadRequest());
	}

	/* ── 후보 고르기 ──────────────────────────────────────── */

	@Test
	void 내_작품은_문제로_안_나온다() throws Exception {
		// 내가 그린 작품만 있으면 낼 문제가 없다. 오류가 아니라 빈 판이다
		long mineA = EvaluationFixtures.insertActiveArtwork(jdbc, meId, styleTagId);
		long mineB = EvaluationFixtures.insertActiveArtwork(jdbc, meId, styleTagId);
		EvaluationFixtures.insertRating(jdbc, mineA, 1_000_000L, 10, 10);
		EvaluationFixtures.insertRating(jdbc, mineB, 1_700_000L, 10, 10);
		artworks.add(mineA);
		artworks.add(mineB);

		// 남의 작품 둘을 지워서 내 것만 남긴다
		long[] others = {artworks.get(0), artworks.get(1)};
		for (long id : others) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id = :id").param("id", id).update();
		}

		String body = mockMvc.perform(post("/api/game/rating/start")
						.with(authentication(actor(meId)))
						.with(csrf()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();

		assertThat(json.readTree(body).path("data").path("total").asInt()).isZero();
	}

	record TestPrincipal(Long userId) implements com.ssafy.aicc.common.security.AuthenticatedPrincipal {
	}
}
