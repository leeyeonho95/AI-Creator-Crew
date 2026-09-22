package com.ssafy.aicc.coach.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.coach.client.CoachProxyClient;
import com.ssafy.aicc.common.api.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import tools.jackson.databind.JsonNode;

/**
 * AI 가이드 프록시(`docs/coaching-api.md`).
 *
 * <pre>
 * 브라우저 ──▶ BE /api/coach/* ──▶ ML /coach/*
 *         ◀──                 ◀── (응답 그대로)
 * </pre>
 *
 * <p>프록시가 필요한 이유는 키다. LLM 을 타는 다섯 엔드포인트(parse·classify·subject-count·
 * subject-ask·compose)가 {@code X-Internal-Key} 를 요구하는데, 브라우저에 두면 devtools 에서 그대로
 * 보인다. CORS·망·로그인 검사도 같이 해결된다.
 *
 * <p><b>저장하지 않고 가공하지 않는다.</b> 받아서 넘기고 받아서 돌려주는 것이 전부다.
 *
 * <p>인증은 {@code SecurityConfig} 의 {@code /api/**} 기본 규칙(authenticated)이 건다.
 * 여기 따로 적지 않는다 — 두 곳에 적으면 한쪽만 고쳐졌을 때 조용히 열린다.
 *
 * <p>응답은 다른 API 와 같은 {@code {data:…}} 봉투에 담는다. 프론트가
 * {@code shared/api/client.ts} 의 {@code request()} 로 부르기 때문이다 — 맨 {@code fetch} 로
 * 두면 CSRF 헤더가 실리지 않아 POST 여섯이 403 이 된다.
 */
@Tag(name = "Coach", description = "AI 가이드 프록시")
@RestController
@RequestMapping("/api/coach")
public class CoachController {

	private final CoachProxyClient client;

	public CoachController(CoachProxyClient client) {
		this.client = client;
	}

	/** 카테고리에서 물을 기준과 선택지. LLM 을 타지 않는다. */
	@Operation(summary = "질문 기준과 선택지")
	@GetMapping("/taxonomy")
	public ApiResponse<JsonNode> taxonomy(@RequestParam(required = false) String category) {
		return ApiResponse.of(client.taxonomy(category));
	}

	/** 첫 입력을 분석한다. 카테고리 판정과 주제 번역이라 LLM 을 탄다. */
	@Operation(summary = "첫 입력 분석")
	@PostMapping("/parse")
	public ApiResponse<JsonNode> parse(@RequestBody(required = false) JsonNode body) {
		return ApiResponse.of(client.post("/coach/parse", body, true));
	}

	/** 답변 한 줄을 네 갈래로 가른다. LLM 을 탄다. */
	@Operation(summary = "답변 분류")
	@PostMapping("/classify")
	public ApiResponse<JsonNode> classify(@RequestBody(required = false) JsonNode body) {
		return ApiResponse.of(client.post("/coach/classify", body, true));
	}

	/** 주어를 개수에 맞춰 다시 옮긴다. 복수형이 불규칙해 코드로는 틀린다. LLM 을 탄다. */
	@Operation(summary = "주어 개수 변환")
	@PostMapping("/subject-count")
	public ApiResponse<JsonNode> subjectCount(@RequestBody(required = false) JsonNode body) {
		return ApiResponse.of(client.post("/coach/subject-count", body, true));
	}

	/**
	 * 주제를 더 또렷하게 할 선택지를 되묻는다. 모델이 그때그때 만들므로 LLM 을 탄다.
	 *
	 * <p>축과 달리 사전으로 못 만든다 — 주제마다 물어볼 것이 다르다. 「고양이」면 품종·색·나이가,
	 * 「풍경」이면 다른 것이 그림을 크게 바꾼다. 이미 구체적이면 {@code needed: false} 로 오고
	 * 화면은 아무것도 띄우지 않는다.
	 */
	@Operation(summary = "주제 되묻기")
	@PostMapping("/subject-ask")
	public ApiResponse<JsonNode> subjectAsk(@RequestBody(required = false) JsonNode body) {
		return ApiResponse.of(client.post("/coach/subject-ask", body, true));
	}

	/**
	 * 지시를 직전 프롬프트에 <b>녹여서</b> 새 프롬프트 하나를 만든다. LLM 을 탄다.
	 *
	 * <p><b>가이드와 성격이 정반대다.</b> 위의 {@code classify}·{@code subject-ask} 는 빠진 것을
	 * 되묻지만, 여기서는 묻지 않는다 — 사용자가 한 말을 그대로 그림으로 옮기기만 한다.
	 * 그래서 응답에 질문도 선택지도 없다. 대화형 스튜디오가 쓴다.
	 *
	 * <p>덧붙이지 않는 것이 핵심이다. 「좀 더 밝게」를 뒤에 이으면
	 * {@code A photograph of a woman at sunset, brighter.} 가 되는데, 모델이 앞뒤를 따로 읽어
	 * 「brighter」가 어디에 걸리는지 모른다.
	 *
	 * <p><b>서버는 대화를 기억하지 않는다.</b> 이력 대신 {@code prev_prompt} 한 줄을 받는다 —
	 * 누적된 프롬프트라 지금까지 말한 것이 이미 다 녹아 있다.
	 */
	@Operation(summary = "대화형 스튜디오 — 지시를 프롬프트에 녹인다")
	@PostMapping("/compose")
	public ApiResponse<JsonNode> compose(@RequestBody(required = false) JsonNode body) {
		return ApiResponse.of(client.post("/coach/compose", body, true));
	}

	/** 고른 것을 프롬프트로 잇는다. 순수 문자열 조립이라 LLM 을 타지 않는다. */
	@Operation(summary = "프롬프트 조립")
	@PostMapping("/assemble")
	public ApiResponse<JsonNode> assemble(@RequestBody(required = false) JsonNode body) {
		return ApiResponse.of(client.post("/coach/assemble", body, false));
	}
}
