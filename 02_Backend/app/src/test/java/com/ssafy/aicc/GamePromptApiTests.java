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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 프롬프트 게임. SC-10
 *
 * <p>여기서만 볼 수 있는 것은 <b>SQL</b>이다 — 공개된 프롬프트만 골라오는지, 태그를 작품별로
 * 제대로 묶는지. 레이팅 게임과 달리 조인이 넷이라(생성 메타 · 대표 화풍 · 해시태그 · 태그 이름)
 * 단위 테스트로는 한 줄도 확인되지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class GamePromptApiTests {

	private static final AtomicLong SEQUENCE = new AtomicLong(800_000L);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private final ObjectMapper json = new ObjectMapper();

	private long meId;
	private long creatorId;
	private long styleTagId;
	private long hashtagId;
	private final List<Long> artworks = new ArrayList<>();

	@BeforeEach
	void seed() {
		long seq = SEQUENCE.incrementAndGet();
		meId = EvaluationFixtures.insertUser(jdbc, "pm" + seq);
		creatorId = EvaluationFixtures.insertUser(jdbc, "pa" + seq);
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-5");
		hashtagId = hashtagId("golmok");
	}

	/** 해시태그 하나. 이미 있으면 그걸 쓴다 — 태그 표는 테스트 사이에 공유된다. */
	private long hashtagId(String code) {
		return jdbc.sql("""
						INSERT INTO tags (category, code, display_name)
						VALUES ('HASHTAG', :code, :name)
						ON CONFLICT (category, code) DO UPDATE SET display_name = EXCLUDED.display_name
						RETURNING id
						""")
				.param("code", code)
				.param("name", "골목")
				.query(Long.class)
				.single();
	}

	/** 프롬프트가 달린 작품 하나. {@code visibility} 로 공개 범위를 고른다. */
	private long withPrompt(String prompt, String visibility, boolean withHashtag) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		jdbc.sql("""
						INSERT INTO artwork_generation_metadata (artwork_id, prompt, model_name, prompt_visibility)
						VALUES (:id, :prompt, 'sdxl', :visibility)
						""")
				.param("id", artworkId)
				.param("prompt", prompt)
				.param("visibility", visibility)
				.update();
		if (withHashtag) {
			jdbc.sql("""
							INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
							VALUES (:artworkId, :tagId, false, 'AI')
							""")
					.param("artworkId", artworkId)
					.param("tagId", hashtagId)
					.update();
		}
		artworks.add(artworkId);
		return artworkId;
	}

	@AfterEach
	void clean() {
		jdbc.sql("DELETE FROM game_sessions WHERE user_id IN (:me, :author)")
				.param("me", meId)
				.param("author", creatorId)
				.update();
		for (Long artworkId : artworks) {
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
				new GameApiTests.TestPrincipal(userId),
				null,
				List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private JsonNode start() throws Exception {
		String body = mockMvc.perform(post("/api/game/prompt/start")
						.with(authentication(actor(meId)))
						.with(csrf()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		return json.readTree(body).path("data");
	}

	/* ── SQL 이 후보를 제대로 골라오나 ────────────────────── */

	@Test
	void 공개된_프롬프트로_문제를_만든다() throws Exception {
		// 같은 화풍 넷이 있어야 정답 하나 + 오답 셋이 된다
		long answer = withPrompt("골목의 빛, 수채", "PUBLIC", true);
		withPrompt("두 번째 지문", "PUBLIC", true);
		withPrompt("세 번째 지문", "PUBLIC", false);
		withPrompt("네 번째 지문", "PUBLIC", false);

		String gameId = start().path("gameId").asText();

		String body = mockMvc.perform(get("/api/game/prompt/{gameId}/quiz", gameId)
						.with(authentication(actor(meId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.choices.length()").value(4))
				.andExpect(jsonPath("$.data.reward").value(5))
				.andReturn()
				.getResponse()
				.getContentAsString();

		JsonNode data = json.readTree(body).path("data");
		assertThat(data.path("prompt").asText()).isNotBlank();
		// 단서는 채점 전에 안 준다
		assertThat(data.path("clues").isMissingNode() || data.path("clues").isEmpty()).isTrue();
		assertThat(answer).isPositive();
	}

	@Test
	void 비공개와_판매용_프롬프트는_출제하지_않는다() throws Exception {
		withPrompt("비공개 지문", "PRIVATE", true);
		withPrompt("또 비공개", "PRIVATE", true);
		withPrompt("세 번째 비공개", "PRIVATE", true);
		withPrompt("네 번째 비공개", "PRIVATE", true);

		// 공개가 하나도 없으니 낼 문제가 없다
		assertThat(start().path("total").asInt()).isZero();
	}

	@Test
	void 같은_화풍_보기가_넷이_안_되면_출제하지_않는다() throws Exception {
		withPrompt("공개 지문 하나", "PUBLIC", true);
		withPrompt("공개 지문 둘", "PUBLIC", true);

		assertThat(start().path("total").asInt()).isZero();
	}

	/* ── 태그를 작품별로 묶는가 ───────────────────────────── */

	@Test
	void 채점하면_그_작품의_태그가_단서로_나온다() throws Exception {
		withPrompt("골목의 빛, 수채", "PUBLIC", true);
		withPrompt("두 번째 지문", "PUBLIC", true);
		withPrompt("세 번째 지문", "PUBLIC", true);
		withPrompt("네 번째 지문", "PUBLIC", true);

		String gameId = start().path("gameId").asText();
		String quiz = mockMvc.perform(get("/api/game/prompt/{gameId}/quiz", gameId)
						.with(authentication(actor(meId))))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		String picked = json.readTree(quiz).path("data").path("choices").get(0).path("workId").asText();

		mockMvc.perform(post("/api/game/prompt/{gameId}/answer", gameId)
						.with(authentication(actor(meId)))
						.with(csrf())
						.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
						.content("{\"workId\":\"" + picked + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.answerId").isNotEmpty())
				.andExpect(jsonPath("$.data.clues[0]").value("골목"))
				.andExpect(jsonPath("$.data.accuracy").isNumber());
	}
}
