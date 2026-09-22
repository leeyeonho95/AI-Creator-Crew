package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.artwork.client.AiAnalysisClient;
import com.ssafy.aicc.artwork.client.AiAnalysisClientException;
import com.ssafy.aicc.artwork.client.AiAnalysisFailure;
import com.ssafy.aicc.artwork.client.AiAnalysisResponse;
import com.ssafy.aicc.artwork.client.AiAnalysisResult;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import tools.jackson.databind.ObjectMapper;

/**
 * `POST /api/studio/classify` — 등록 <b>전</b> 초안 분류(`docs/업로드_즉시분류_계획.md`).
 *
 * <p>올리기 화면의 「올리기」가 이 경로를 부르고, 다음 화면이 그 결과로 대표 화풍을 적는다.
 *
 * <p><b>styleId 가 숫자여야 한다</b>는 것이 이 시험의 핵심이다. 화면은 이 값을
 * {@code /api/styles} 의 {@code id}("1")와 맞춰 이름을 찾고, 등록할 때 {@code Number()} 로
 * 바꿔 {@code primaryStyleId} 로 보낸다. 태그 코드("style-1")를 주면 거기서 NaN 이 되어
 * <b>등록 버튼이 예외로 죽는다.</b> 실제로 그렇게 되어 있었다.
 *
 * <p>AI 서버는 띄우지 않는다. 이 경로가 <b>무엇을 넘기고 무엇을 돌려주는지</b>만 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "aicc.ai.enabled=true")
@AutoConfigureMockMvc
class DraftClassifyApiTests {

	private static final String PATH = "/api/studio/classify";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@MockitoBean
	private AiAnalysisClient client;

	/** 정상 경로. 화면이 읽는 칸이 전부 차야 한다. */
	@Test
	void classifiesAnImageWithoutCreatingAnArtwork() throws Exception {
		long styleId = tagId("STYLE", "style-1");
		long subjectId = tagId("SUBJECT", "subject-6");
		long moodId = tagId("MOOD", "mood-1");
		when(client.analyze(any(byte[].class), anyString(), anyString())).thenReturn(result());

		long before = artworkCount();

		mockMvc.perform(multipart(PATH).file(png()).with(authentication(actor())).with(csrf()))
				.andExpect(status().isOk())
				// **숫자 id 다.** 코드(style-1)면 화면의 numericId() 가 죽는다.
				.andExpect(jsonPath("$.data.primary.styleId").value(String.valueOf(styleId)))
				.andExpect(jsonPath("$.data.primary.confidence").value(0.9992))
				// 대표 외 후보 화풍을 ML 이 주지 않는다. 화면은 빈 배열을 「확신함」으로 읽는다.
				.andExpect(jsonPath("$.data.candidates").isEmpty())
				.andExpect(jsonPath("$.data.secondary[0]").value(String.valueOf(subjectId)))
				.andExpect(jsonPath("$.data.secondary[1]").value(String.valueOf(moodId)))
				// tags 는 화면에 그대로 찍히는 한글 이름이다. 코드가 아니다.
				.andExpect(jsonPath("$.data.tags[0]").value("사실적"))
				// **VLM 이 낸 키워드도 같은 칸에 온다.** 화면이 해시태그 후보로 그린다.
				.andExpect(jsonPath("$.data.tags").value(org.hamcrest.Matchers.hasItems("창가", "자연광")))
				.andExpect(jsonPath("$.data.safety.verdict").value("review"))
				.andExpect(jsonPath("$.data.styleChangeLeft").value(1));

		// **아무것도 저장하지 않는다.** 등록하지 않고 떠난 사람의 쓰레기가 쌓이면 안 된다.
		Assertions.assertThat(artworkCount()).isEqualTo(before);
	}

	/** 바이트가 그대로 ML 로 간다. 파일명도 같이 넘어간다. */
	@Test
	void forwardsTheBytesAndTheFilename() throws Exception {
		when(client.analyze(any(byte[].class), anyString(), anyString())).thenReturn(result());

		mockMvc.perform(multipart(PATH).file(png()).with(authentication(actor())).with(csrf()))
				.andExpect(status().isOk());

		ArgumentCaptor<byte[]> bytes = ArgumentCaptor.forClass(byte[].class);
		ArgumentCaptor<String> artworkId = ArgumentCaptor.forClass(String.class);
		verify(client).analyze(bytes.capture(), eq("cat.png"), artworkId.capture());
		Assertions.assertThat(bytes.getValue()).isNotEmpty();
		// 초안에는 작품 id 가 없다. 매번 새 값이라야 남의 응답을 자기 것으로 읽지 않는다.
		Assertions.assertThat(artworkId.getValue()).startsWith("draft-");
	}

	/**
	 * 태깅이 실패하면 {@code primary} 가 null 이다.
	 *
	 * <p>화면은 그것을 「AI 가 판단하지 못함」으로 읽고 사용자가 직접 고르게 한다. 500 을 내면
	 * 올리기가 통째로 막힌다 — 분류는 <b>도우미</b>지 관문이 아니다.
	 */
	@Test
	void reportsNoPrimaryWhenTaggingFailed() throws Exception {
		when(client.analyze(any(byte[].class), anyString(), anyString())).thenReturn(failedTagging());

		mockMvc.perform(multipart(PATH).file(png()).with(authentication(actor())).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.primary").doesNotExist())
				.andExpect(jsonPath("$.data.tags").isEmpty())
				.andExpect(jsonPath("$.data.safety.verdict").value("review"));
	}

	/** 사전에 없는 코드는 건너뛴다. 하나가 낯설다고 화면 전체를 못 띄울 이유가 없다. */
	@Test
	void skipsCodesThatAreNotInTheVocabulary() throws Exception {
		long styleId = tagId("STYLE", "style-1");
		when(client.analyze(any(byte[].class), anyString(), anyString()))
				.thenReturn(withUnknownSubject());

		mockMvc.perform(multipart(PATH).file(png()).with(authentication(actor())).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.primary.styleId").value(String.valueOf(styleId)))
				.andExpect(jsonPath("$.data.secondary").isEmpty());
	}

	/** 빈 파일은 400 이다. GPU 를 태울 이유가 없다. */
	@Test
	void rejectsAnEmptyFile() throws Exception {
		mockMvc.perform(multipart(PATH)
						.file(new MockMultipartFile("file", "empty.png", "image/png", new byte[0]))
						.with(authentication(actor())).with(csrf()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_IMAGE"));
	}

	/** AI 서버가 죽어 있으면 503 이다. 화면이 말풍선으로 받는다. */
	@Test
	void tellsTheUserWhenTheAiServerIsDown() throws Exception {
		when(client.analyze(any(byte[].class), anyString(), anyString()))
				.thenThrow(new AiAnalysisClientException(AiAnalysisFailure.UNAVAILABLE, null, null));

		mockMvc.perform(multipart(PATH).file(png()).with(authentication(actor())).with(csrf()))
				.andExpect(status().isServiceUnavailable());
	}

	/** 로그인한 사람만. 아니면 누구나 GPU 를 태울 수 있다. */
	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(multipart(PATH).file(png()).with(csrf()))
				.andExpect(status().isUnauthorized());
	}

	/** CSRF 없이 POST 하면 막힌다. 프론트 `request()` 가 헤더를 붙인다. */
	@Test
	void refusesAPostWithoutCsrf() throws Exception {
		mockMvc.perform(multipart(PATH).file(png()).with(authentication(actor())))
				.andExpect(status().isForbidden());
	}

	// ── 거들기 ────────────────────────────────────────────────

	private static MockMultipartFile png() {
		return new MockMultipartFile("file", "cat.png", "image/png", new byte[] { 1, 2, 3, 4 });
	}

	/**
	 * 태그 id 를 찾고, 없으면 만든다.
	 *
	 * <p><b>시험 DB 에는 STYLE 밖에 없다.</b> 마이그레이션이 심는 것은 화풍뿐이고
	 * SUBJECT·MOOD 는 기동 1분 뒤 어휘 동기화({@code AiVocabularySyncScheduler})가 ML 에서
	 * 받아 채운다. 시험은 AI 서버를 안 띄우므로 그 경로가 돌지 않는다.
	 */
	private long tagId(String category, String code) {
		return jdbc.sql("SELECT id FROM tags WHERE category = :c AND code = :k")
				.param("c", category).param("k", code).query(Long.class).optional()
				.orElseGet(() -> jdbc.sql(
						"INSERT INTO tags (category, code, display_name, sort_order, taxonomy_version) "
								+ "VALUES (:c, :k, :n, :o, '0.2') RETURNING id")
						.param("c", category).param("k", code)
						.param("n", "시험-" + code)
						// 마이그레이션이 심은 화풍(sort_order 0~6)과 안 겹치게 멀리 둔다.
						// uk_tags_taxonomy_sort_order 가 (category, parent_id, sort_order) 유니크다.
						.param("o", 900 + Math.abs(code.hashCode() % 90))
						.query(Long.class).single());
	}

	private long artworkCount() {
		return jdbc.sql("SELECT count(*) FROM artworks").query(Long.class).single();
	}

	private AiAnalysisResult result() {
		AiAnalysisResponse response = new AiAnalysisResponse(
				"0.2", "draft-x",
				new AiAnalysisResponse.Tags(
						List.of(new AiAnalysisResponse.TagResult("style-1", new BigDecimal("0.9992"), null)),
						List.of(new AiAnalysisResponse.TagResult("subject-6", new BigDecimal("0.40"), null)),
						List.of(new AiAnalysisResponse.TagResult("mood-1", new BigDecimal("0.74"), null))),
				new AiAnalysisResponse.ComponentResult("ok", null),
				new AiAnalysisResponse.ModerationResult("failed", "review", Map.of(), List.of()),
				new AiAnalysisResponse.Model("clip + qwen2.5vl:7b", "qwen2.5vl:7b"),
				// VLM 이 낸 자유 태그. 사전에 없는 낱말이라 축에는 못 들어가고 검색에만 쓴다.
				List.of("창가", "자연광"), null, List.of("window", "daylight"),
				1316, Map.of(), false);
		return new AiAnalysisResult(response, objectMapper.valueToTree(response));
	}

	private AiAnalysisResult failedTagging() {
		AiAnalysisResponse response = new AiAnalysisResponse(
				"0.2", "draft-x",
				new AiAnalysisResponse.Tags(List.of(), List.of(), List.of()),
				new AiAnalysisResponse.ComponentResult("failed", "tagger unavailable"),
				new AiAnalysisResponse.ModerationResult("failed", "review", Map.of(), List.of()),
				new AiAnalysisResponse.Model("n/a", "none"),
				List.of(), null, List.of(), 12, Map.of(), false);
		return new AiAnalysisResult(response, objectMapper.valueToTree(response));
	}

	private AiAnalysisResult withUnknownSubject() {
		AiAnalysisResponse response = new AiAnalysisResponse(
				"0.2", "draft-x",
				new AiAnalysisResponse.Tags(
						List.of(new AiAnalysisResponse.TagResult("style-1", new BigDecimal("0.80"), null)),
						List.of(new AiAnalysisResponse.TagResult("subject-9999", new BigDecimal("0.50"), null)),
						List.of()),
				new AiAnalysisResponse.ComponentResult("ok", null),
				new AiAnalysisResponse.ModerationResult("ok", "allow", Map.of(), List.of()),
				new AiAnalysisResponse.Model("clip", "none"),
				List.of(), null, List.of(), 900, Map.of(), false);
		return new AiAnalysisResult(response, objectMapper.valueToTree(response));
	}

	private static UsernamePasswordAuthenticationToken actor() {
		AuthenticatedPrincipal principal = () -> 1L;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
