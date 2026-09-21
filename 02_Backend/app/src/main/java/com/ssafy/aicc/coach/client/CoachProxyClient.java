package com.ssafy.aicc.coach.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.coach.config.CoachClientConfiguration;
import com.ssafy.aicc.coach.config.CoachProperties;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

import tools.jackson.databind.JsonNode;

/**
 * AI 서버의 {@code /coach/*} 를 그대로 부른다.
 *
 * <p><b>응답을 가공하지 않는다.</b> 키 이름 하나만 바꿔도 화면 타입이 깨진다 —
 * 실제로 주제를 {@code en} 으로 보냈는데 서버는 {@code value_en} 을 읽고 있어 한 번 터졌다
 * (`docs/coaching-api.md` §1). 그래서 {@link JsonNode} 로 받아 그대로 올린다.
 *
 * <p>저장하지 않는다. 가이드 서버는 무상태이고, 세션은 화면이 들고 있다가 매 요청에 통째로
 * 보낸다. 그래서 이 프록시에 테이블도 캐시도 없다.
 */
@Component
public class CoachProxyClient {

	private static final Logger log = LoggerFactory.getLogger(CoachProxyClient.class);

	private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

	private final RestClient restClient;
	private final RestClient llmRestClient;
	private final CoachProperties properties;

	public CoachProxyClient(
			@Qualifier(CoachClientConfiguration.COACH_REST_CLIENT) RestClient restClient,
			@Qualifier(CoachClientConfiguration.COACH_LLM_REST_CLIENT) RestClient llmRestClient,
			CoachProperties properties
	) {
		this.restClient = restClient;
		this.llmRestClient = llmRestClient;
		this.properties = properties;
	}

	/** {@code GET /coach/taxonomy}. LLM 을 타지 않는다. */
	public JsonNode taxonomy(String category) {
		return execute("/coach/taxonomy", () -> restClient.get()
				.uri(builder -> {
					builder.path("/coach/taxonomy");
					if (category != null && !category.isBlank()) {
						builder.queryParam("category", category);
					}
					return builder.build();
				})
				.headers(headers -> internalKey(headers::set))
				.retrieve()
				.body(JsonNode.class));
	}

	/**
	 * {@code POST /coach/*}.
	 *
	 * @param llm LLM 을 타는 호출이면 {@code true}. 시간 제한이 달라진다
	 */
	public JsonNode post(String path, JsonNode body, boolean llm) {
		RestClient client = llm ? llmRestClient : restClient;
		return execute(path, () -> client.post()
				.uri(path)
				.headers(headers -> internalKey(headers::set))
				// 본문이 없으면 pydantic 이 422 를 준다. 빈 객체로 맞춰 준다
				.body(body == null ? EMPTY_BODY : body)
				.retrieve()
				.body(JsonNode.class));
	}

	private static final String EMPTY_BODY = "{}";

	/**
	 * 키가 비어 있으면 헤더를 아예 안 붙인다.
	 *
	 * <p>ML 은 자기 {@code INTERNAL_KEY} 가 비면 검사를 끄므로(`05_ML/auth.py`) 로컬에서는
	 * 없어도 통한다. 빈 값을 실어 보내면 「키를 보냈는데 틀렸다」와 구분이 안 된다.
	 */
	private void internalKey(java.util.function.BiConsumer<String, String> setter) {
		String key = properties.internalKey();
		if (key != null && !key.isBlank()) {
			setter.accept(INTERNAL_KEY_HEADER, key);
		}
	}

	private static JsonNode execute(String path, RequestCall call) {
		try {
			JsonNode body = call.execute();
			if (body == null || body.isNull()) {
				// 200 인데 몸통이 없다. 화면은 키를 꺼내 쓰므로 여기서 멈추는 편이 낫다
				log.error("AI 가이드 응답이 비어 있습니다 path={}", path);
				throw new BusinessException(
						CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버 응답을 읽지 못했습니다.");
			}
			return body;
		} catch (BusinessException exception) {
			throw exception;
		} catch (RestClientResponseException exception) {
			throw fromHttpError(path, exception);
		} catch (ResourceAccessException exception) {
			// 연결 실패·시간 초과. Ollama 가 안 떠 있으면 여기로 온다
			log.warn("AI 가이드 호출 실패 path={}", path, exception);
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버에 연결하지 못했습니다.");
		} catch (RestClientException exception) {
			log.warn("AI 가이드 호출 실패 path={}", path, exception);
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버 응답을 읽지 못했습니다.");
		}
	}

	private static BusinessException fromHttpError(String path, RestClientResponseException exception) {
		int status = exception.getStatusCode().value();
		if (status == 400 || status == 422) {
			// 사용자가 보낸 값이 틀렸다. 그대로 400 으로 내린다
			return new BusinessException(CommonErrorCode.INVALID_REQUEST, "AI 서버가 요청을 거절했습니다.");
		}
		if (status == 401) {
			// 우리 설정이 틀린 것이다. 사용자가 할 수 있는 일이 없으므로 503 으로 내리고 로그를 남긴다
			log.error("AI 가이드 인증 실패 — ML_INTERNAL_KEY 를 확인할 것 path={}", path);
			return new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버 인증에 실패했습니다.");
		}
		log.warn("AI 가이드 오류 응답 path={} status={}", path, status);
		return new BusinessException(
				CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버가 응답하지 않습니다.");
	}

	@FunctionalInterface
	private interface RequestCall {
		JsonNode execute();
	}
}
