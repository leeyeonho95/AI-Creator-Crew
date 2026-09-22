package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ssafy.aicc.coach.client.CoachProxyClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * `/api/coach/*` — AI 가이드 프록시(`docs/coaching-api.md`).
 *
 * <p>AI 서버는 띄우지 않는다. <b>프록시가 무엇을 넘기고 무엇을 돌려주는지</b>를 본다 —
 * 키 이름 하나만 바뀌어도 화면 타입이 깨지고, 실제로 그렇게 한 번 터졌다
 * (주제를 {@code en} 으로 보냈는데 서버는 {@code value_en} 을 읽고 있었다).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class CoachProxyApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@MockitoBean
	private CoachProxyClient client;

	/**
	 * ML 응답을 <b>한 글자도 고치지 않고</b> 올린다.
	 *
	 * <p>{@code value_en}·{@code asked_axis} 처럼 스네이크케이스가 그대로 나가야 한다.
	 * 우리 규약(카멜케이스)에 맞추려고 손대면 화면이 키를 못 찾는다.
	 */
	@Test
	void passesTheAnswerThroughUntouched() throws Exception {
		when(client.post(eq("/coach/parse"), any(), eq(true))).thenReturn(json("""
				{"category":"person",
				 "axes":{"subject":{"level":2,"value_ko":"여자","value_en":"a woman","subject_count":1}},
				 "notes":[],"meters":[{"total_ms":12}]}"""));

		mockMvc.perform(post("/api/coach/parse").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"비 온 뒤 골목을 걷는 여자\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.category").value("person"))
				.andExpect(jsonPath("$.data.axes.subject.value_en").value("a woman"))
				.andExpect(jsonPath("$.data.axes.subject.subject_count").value(1))
				.andExpect(jsonPath("$.data.meters[0].total_ms").value(12));
	}

	/** 요청 몸통도 그대로 간다. 화면이 보낸 키를 프록시가 다시 적지 않는다. */
	@Test
	void forwardsTheRequestBodyAsItIs() throws Exception {
		when(client.post(eq("/coach/classify"), any(), eq(true))).thenReturn(json("{\"axis\":\"lighting\"}"));

		mockMvc.perform(post("/api/coach/classify").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"노을빛으로\",\"asked_axis\":\"lighting\",\"allow_askback\":true}"))
				.andExpect(status().isOk());

		ArgumentCaptor<JsonNode> captor = ArgumentCaptor.forClass(JsonNode.class);
		verify(client).post(eq("/coach/classify"), captor.capture(), eq(true));
		JsonNode sent = captor.getValue();
		assertThat(sent.get("text").asString()).isEqualTo("노을빛으로");
		assertThat(sent.get("asked_axis").asString()).isEqualTo("lighting");
		assertThat(sent.get("allow_askback").asBoolean()).isTrue();
	}

	@Test
	void passesTheCategoryToTheTaxonomy() throws Exception {
		when(client.taxonomy("person")).thenReturn(json("{\"categories\":{\"person\":\"인물\"}}"));

		mockMvc.perform(get("/api/coach/taxonomy").param("category", "person")
						.with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.categories.person").value("인물"));

		verify(client).taxonomy("person");
	}

	/** 카테고리를 빼면 전부 온다. null 이 그대로 내려가야 ML 이 전체를 준다. */
	@Test
	void asksForEverythingWhenNoCategoryIsGiven() throws Exception {
		when(client.taxonomy(null)).thenReturn(json("{\"order\":[\"style\"]}"));

		mockMvc.perform(get("/api/coach/taxonomy").with(authentication(actor())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.order[0]").value("style"));

		verify(client).taxonomy(null);
	}

	/**
	 * 여섯 번째 프록시. <b>이것만 오래 빠져 있었다.</b>
	 *
	 * <p>화면은 이미 {@code /api/coach/subject-ask} 를 부르고 있었고, 없는 동안 404 를 받아
	 * 되묻기를 통째로 건너뛰었다. 「고양이」라고만 써도 주제를 확정으로 치고 넘어갔다는 뜻이다.
	 *
	 * <p>LLM 을 타므로 {@code llm=true} 다. {@code assemble} 과 달리 시간 제한이 길게 잡힌다 —
	 * {@code false} 로 넘기면 짧은 쪽 제한에 걸려 멀쩡한 요청이 끊긴다.
	 */
	@Test
	void proxiesTheSubjectAskThatUsedToBeMissing() throws Exception {
		// 키는 `05_ML/coaching/llm.py` 의 verify_subject_ask 가 정한다 —
		// needed · question · options[].{ko,en}. 화면 타입(`SubjectAsk`)도 이 이름이다.
		when(client.post(eq("/coach/subject-ask"), any(), eq(true))).thenReturn(json("""
				{"needed":true,
				 "question":"어떤 고양이인가요?",
				 "options":[{"ko":"샴","en":"a siamese cat"},
				            {"ko":"검은 고양이","en":"a black cat"},
				            {"ko":"새끼 고양이","en":"a kitten"}],
				 "meter":{"total_ms":420}}"""));

		mockMvc.perform(post("/api/coach/subject-ask").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"value_ko\":\"고양이\",\"category\":\"animal\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.needed").value(true))
				.andExpect(jsonPath("$.data.question").value("어떤 고양이인가요?"))
				// 선택지의 en 은 조각이 아니라 **완성된 주제**다. 화면이 그대로 쓴다.
				.andExpect(jsonPath("$.data.options[0].en").value("a siamese cat"))
				.andExpect(jsonPath("$.data.options[0].ko").value("샴"))
				.andExpect(jsonPath("$.data.options.length()").value(3));

		ArgumentCaptor<JsonNode> captor = ArgumentCaptor.forClass(JsonNode.class);
		verify(client).post(eq("/coach/subject-ask"), captor.capture(), eq(true));
		assertThat(captor.getValue().get("value_ko").asString()).isEqualTo("고양이");
	}

	/**
	 * 일곱 번째 프록시. <b>대화형 스튜디오가 쓴다.</b>
	 *
	 * <p>화면은 이미 {@code /api/coach/compose} 를 부르고 있었고, 없는 동안 404 를 받아
	 * 대화 한 턴이 통째로 죽었다. 계약 점검(`check-contracts.sh` ⑥)이 이것을 잡아
	 * 빌드가 멈췄다.
	 *
	 * <p>LLM 을 타므로 {@code llm=true} 다. {@code assemble} 과 달리 시간 제한이 긴 쪽으로
	 * 가야 한다 — {@code false} 로 넘기면 짧은 제한에 걸려 멀쩡한 요청이 끊긴다.
	 */
	@Test
	void proxiesTheConversationalCompose() throws Exception {
		// 키는 `05_ML/coaching/router.py` 의 compose 가 정한다 — prompt · notes · meter.
		when(client.post(eq("/coach/compose"), any(), eq(true))).thenReturn(json("""
				{"prompt":"A photograph of a woman at sunset, brighter lighting",
				 "notes":[],
				 "meter":{"total_ms":1180}}"""));

		mockMvc.perform(post("/api/coach/compose").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"instruction_ko\":\"좀 더 밝게\","
								+ "\"prev_prompt\":\"A photograph of a woman at sunset\","
								+ "\"prev_facts\":null}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt")
						.value("A photograph of a woman at sunset, brighter lighting"))
				// notes 가 비어 있는 게 정상이다 — 차 있으면 모델이 물러섰다는 뜻이다.
				.andExpect(jsonPath("$.data.notes").isEmpty());

		ArgumentCaptor<JsonNode> captor = ArgumentCaptor.forClass(JsonNode.class);
		verify(client).post(eq("/coach/compose"), captor.capture(), eq(true));
		JsonNode sent = captor.getValue();
		// 서버는 대화를 기억하지 않는다. 직전 프롬프트를 화면이 들고 와야 이어진다.
		assertThat(sent.get("instruction_ko").asString()).isEqualTo("좀 더 밝게");
		assertThat(sent.get("prev_prompt").asString()).isEqualTo("A photograph of a woman at sunset");
	}

	/** 조립은 LLM 을 타지 않는다. 시간 제한이 갈려 있으므로 그 갈래를 지킨다. */
	@Test
	void treatsAssembleAsTheFastPath() throws Exception {
		when(client.post(eq("/coach/assemble"), any(), eq(false)))
				.thenReturn(json("{\"prompt\":\"A photograph of a woman.\",\"unslotted\":[]}"));

		mockMvc.perform(post("/api/coach/assemble").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"axes\":{},\"prompt_style\":\"narrative\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.prompt").value("A photograph of a woman."));

		verify(client).post(eq("/coach/assemble"), any(), eq(false));
	}

	/**
	 * AI 서버가 죽어 있을 때.
	 *
	 * <p>지금 `parse`·`classify`·`subject-count` 는 Ollama 가 있어야 하는데 `ml` 컨테이너에는
	 * 없다. 그래서 이 경로가 <b>당분간 기본 동작</b>이다 — 화면이 말풍선으로 받는다.
	 */
	@Test
	void tellsTheUserWhenTheAiServerIsDown() throws Exception {
		when(client.post(eq("/coach/parse"), any(), eq(true))).thenThrow(new BusinessException(
				CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버에 연결하지 못했습니다."));

		mockMvc.perform(post("/api/coach/parse").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"잠자는 고양이\"}"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("EXTERNAL_SERVICE_UNAVAILABLE"));
	}

	/** LLM 을 태우는 호출이라 로그인한 사람만 쓴다. */
	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/coach/taxonomy"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	/**
	 * CSRF 없이 POST 하면 막힌다.
	 *
	 * <p>프론트가 맨 {@code fetch} 를 쓰던 때 이 벽에 부딪혔다. 지금은
	 * {@code shared/api/client.ts} 의 {@code request()} 가 헤더를 붙인다 —
	 * 이 테스트가 그 사실을 붙잡아 둔다.
	 */
	@Test
	void refusesAPostWithoutCsrf() throws Exception {
		mockMvc.perform(post("/api/coach/parse").with(authentication(actor()))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"잠자는 고양이\"}"))
				.andExpect(status().isForbidden());
	}

	private JsonNode json(String raw) {
		return objectMapper.readTree(raw);
	}

	private static UsernamePasswordAuthenticationToken actor() {
		AuthenticatedPrincipal principal = () -> 1L;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
