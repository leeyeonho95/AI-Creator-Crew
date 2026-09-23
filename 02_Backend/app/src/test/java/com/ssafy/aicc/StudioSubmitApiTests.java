package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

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
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * `POST /api/studio/works/{workId}/submit` — 스튜디오 출품.
 *
 * <p><b>본질은 숨김을 푸는 것이다.</b> 생성물은 만들어질 때 감춰진다 — 그러지 않으면
 * {@code GET /api/works/{id}/download} 가 permitAll 이라 소각도 판정도 거치기 전에
 * 순차 id 를 찍어 본 제3자가 원본을 내려받는다. 나머지(설명·태그·공개범위)는 부속이다.
 *
 * <p>이 경로가 없어서 확인 화면의 등록 버튼이 404 였다. 그림은 만들어졌고 태그도 붙었는데
 * 출품만 안 됐다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StudioSubmitApiTests {

	private static final String PATH = "/api/studio/works/{workId}/submit";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private jakarta.persistence.EntityManager entityManager;

	/** 정상 출품. <b>숨김이 풀려야 갤러리에 뜬다.</b> */
	@Test
	void unhidesTheArtworkSoItAppearsInTheGallery() throws Exception {
		long userId = user();
		long workId = generated(userId);
		long styleId = styleTagId();

		mockMvc.perform(submit(userId, workId, """
						{"styleId":"%d","tags":["밤","도시 골목"],"description":"비 온 뒤",
						 "model":"sdxl-base","prompt":"a rainy alley",
						 "promptVisibility":"public","promptPrice":null}""".formatted(styleId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(workId)));

		entityManager.flush();
		assertThat(hidden(workId)).isFalse();
		// ck_artworks_hidden_at 이 둘의 짝을 강제한다. 하나만 바꾸면 INSERT 가 거절된다.
		assertThat(hiddenAt(workId)).isNull();
		assertThat(column(workId, "intention_description")).isEqualTo("비 온 뒤");
		assertThat(column(workId, "declared_style_tag_id")).isEqualTo(String.valueOf(styleId));
	}

	/**
	 * <b>제목을 받는다.</b>
	 *
	 * <p>전에는 이 칸이 없어서 스튜디오 작품의 제목이 생성 프롬프트 그대로였다 —
	 * 갤러리 카드에 영어 프롬프트가 벽 라벨처럼 걸렸다. 파일로 올리는 길은 처음부터
	 * 제목을 받고 있었고, 두 경로가 같은 것을 물어야 한다.
	 */
	@Test
	void takesTheTitleTheScreenSends() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, """
						{"title":"비 온 뒤 골목","promptVisibility":"public"}"""))
				.andExpect(status().isOk());

		entityManager.flush();
		assertThat(column(workId, "title")).isEqualTo("비 온 뒤 골목");
	}

	/**
	 * 제목을 안 보내면 <b>생성 때 값을 그대로 둔다.</b>
	 *
	 * <p>{@code artworks.title} 이 {@code NOT NULL} 이라 빈 값으로 덮으면 INSERT 가 튕긴다.
	 * 프롬프트가 제목으로 들어가 있는 편이 제목이 사라지는 것보다 낫다.
	 */
	@Test
	void keepsTheGeneratedTitleWhenTheScreenSendsNothing() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, """
						{"title":"   ","promptVisibility":"public"}"""))
				.andExpect(status().isOk());

		entityManager.flush();
		assertThat(column(workId, "title")).isEqualTo("출품 시험");
	}

	/** 서버 한도는 파일 경로와 <b>같은 150자</b>다. 넘으면 400 이다. */
	@Test
	void rejectsATitleLongerThanTheColumn() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId,
						"{\"title\":\"%s\"}".formatted("가".repeat(151))))
				.andExpect(status().isBadRequest());
	}

	/**
	 * 해시태그는 <b>사람이 손본 것</b>이라 {@code source='USER'} 다.
	 *
	 * <p>공백을 지우고 소문자로 내린다 — 파일 업로드 경로와 같은 규칙이라야 같은 태그로 모인다.
	 */
	@Test
	void attachesHashtagsAsUserTags() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, """
						{"tags":["밤","도시 골목"],"promptVisibility":"public"}"""))
				.andExpect(status().isOk());

		entityManager.flush();
		assertThat(hashtags(workId)).containsExactlyInAnyOrder("밤", "도시골목");
	}

	/** 프롬프트 공개 범위가 <b>소문자</b>로 온다. 대문자만 받으면 500 이 난다. */
	@Test
	void acceptsTheLowercaseVisibilityTheScreenSends() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, """
						{"promptVisibility":"for_sale","promptPrice":"5"}"""))
				.andExpect(status().isOk());

		entityManager.flush();
		assertThat(metadata(workId, "prompt_visibility")).isEqualTo("FOR_SALE");
		assertThat(metadata(workId, "prompt_price_raw")).isEqualTo("5");
	}

	/**
	 * 프롬프트·모델을 비워 보내면 <b>생성 때 값을 지우지 않는다.</b>
	 *
	 * <p>화면은 두 칸을 비운 채로도 출품할 수 있다. 빈 값으로 덮으면 무엇으로 만들었는지가
	 * 사라지고 되돌릴 방법이 없다.
	 */
	@Test
	void keepsTheOriginalPromptWhenTheScreenSendsNothing() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, """
						{"prompt":null,"model":null,"promptVisibility":"private"}"""))
				.andExpect(status().isOk());

		entityManager.flush();
		assertThat(metadata(workId, "prompt")).isEqualTo("a sleeping cat");
		assertThat(metadata(workId, "model_name")).isEqualTo("sdxl-base");
	}

	/** 두 번 눌러도 같은 답이다. 화면이 재시도하거나 뒤로 갔다 오는 자리다. */
	@Test
	void isIdempotent() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, "{\"promptVisibility\":\"public\"}"))
				.andExpect(status().isOk());
		mockMvc.perform(submit(userId, workId, "{\"promptVisibility\":\"public\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(workId)));
	}

	/** 본문 없이 눌러도 출품된다. 숨김을 푸는 것이 본질이고 나머지는 부속이다. */
	@Test
	void submitsWithAnEmptyBody() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(post(PATH, workId).with(authentication(actor(userId))).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isOk());

		entityManager.flush();
		assertThat(hidden(workId)).isFalse();
	}

	/** 파일로 올린 작품은 이 경로로 출품하지 않는다. 두 흐름을 섞지 않는다. */
	@Test
	void refusesAnUploadedArtwork() throws Exception {
		long userId = user();
		long workId = uploaded(userId);

		mockMvc.perform(submit(userId, workId, "{\"promptVisibility\":\"public\"}"))
				.andExpect(status().isConflict());
	}

	/** 없는 화풍은 400 이다. 매칭 기준이라 아무 값이나 받으면 안 된다. */
	@Test
	void rejectsAnUnknownStyle() throws Exception {
		long userId = user();
		long workId = generated(userId);

		mockMvc.perform(submit(userId, workId, "{\"styleId\":\"999999\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	/** 남의 작품은 없는 것과 같다. 존재 여부를 알려 줄 이유가 없다. */
	@Test
	void hidesSomeoneElsesWork() throws Exception {
		long workId = generated(user());

		mockMvc.perform(submit(user(), workId, "{}"))
				.andExpect(status().isNotFound());
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(post(PATH, 1).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
	}

	// ── 거들기 ────────────────────────────────────────────────

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder submit(
			long userId, long workId, String body) {
		return post(PATH, workId).with(authentication(actor(userId))).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private long user() {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "출품-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	private long generated(long userId) {
		long workId = artwork(userId, "GENERATED", true);
		jdbc.sql("""
				INSERT INTO artwork_generation_metadata
				    (artwork_id, prompt, model_name, seed, prompt_visibility)
				VALUES (:a, 'a sleeping cat', 'sdxl-base', '42', 'PRIVATE')""")
				.param("a", workId).update();
		return workId;
	}

	private long uploaded(long userId) {
		return artwork(userId, "UPLOADED", false);
	}

	/**
	 * {@code ck_artworks_upload_state} 가 업로드가 끝난 상태에 치수·해시까지 요구한다.
	 * {@code ck_artworks_hidden_at} 은 {@code hidden} 과 {@code hidden_at} 의 짝을 강제한다.
	 */
	private long artwork(long userId, String origin, boolean hidden) {
		return jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, hidden, hidden_at,
				    image_object_key, image_original_filename, image_content_type,
				    image_size_bytes, image_width, image_height, image_sha256_hash,
				    upload_expires_at, upload_completed_at
				)
				VALUES (:u, '출품 시험', :o, 'ACTIVE', :h, :ha, :k, 'x.png', 'image/png',
				        1024, 1024, 1024, :s,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id""")
				.param("u", userId).param("o", origin)
				.param("h", hidden).param("ha", hidden ? java.time.OffsetDateTime.now() : null)
				.param("k", "works/" + userId + "/" + UUID.randomUUID() + ".png")
				// uk_artworks_creator_image_hash 가 있다. 작품마다 달라야 한다.
				.param("s", UUID.randomUUID().toString().replace("-", "")
						+ UUID.randomUUID().toString().replace("-", ""))
				.query(Long.class).single();
	}

	private long styleTagId() {
		return jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active ORDER BY id LIMIT 1")
				.query(Long.class).single();
	}

	private boolean hidden(long workId) {
		return jdbc.sql("SELECT hidden FROM artworks WHERE id = :id")
				.param("id", workId).query(Boolean.class).single();
	}

	private Object hiddenAt(long workId) {
		return jdbc.sql("SELECT hidden_at FROM artworks WHERE id = :id")
				.param("id", workId).query(java.time.OffsetDateTime.class).optional().orElse(null);
	}

	private String column(long workId, String name) {
		return jdbc.sql("SELECT " + name + "::text FROM artworks WHERE id = :id")
				.param("id", workId).query(String.class).optional().orElse(null);
	}

	private String metadata(long workId, String name) {
		return jdbc.sql("SELECT " + name + "::text FROM artwork_generation_metadata WHERE artwork_id = :id")
				.param("id", workId).query(String.class).optional().orElse(null);
	}

	private List<String> hashtags(long workId) {
		return jdbc.sql("""
				SELECT t.code FROM artwork_tags at JOIN tags t ON t.id = at.tag_id
				 WHERE at.artwork_id = :id AND t.category = 'HASHTAG' AND at.source = 'USER'""")
				.param("id", workId).query(String.class).list();
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
