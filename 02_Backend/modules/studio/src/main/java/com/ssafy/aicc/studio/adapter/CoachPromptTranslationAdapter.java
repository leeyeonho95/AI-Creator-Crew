package com.ssafy.aicc.studio.adapter;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.coach.client.CoachProxyClient;
import com.ssafy.aicc.studio.application.PromptTranslationPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code coach.parse} 로 한국어 프롬프트를 영어로 옮긴다(`docs/BE-QUEUE-CONTRACT.md` §3-①).
 *
 * <p><b>왜 parse 하나인가.</b> 문서의 전 체인은 넷이다 — parse → classify → assemble →
 * generate. 그중 classify 는 <b>되묻기</b>이고 assemble 은 <b>고른 기준들을 문장으로 잇는</b>
 * 단계다. 둘 다 사용자가 화면에서 답을 골라야 성립한다.
 *
 * <p>그런데 parse 만으로도 번역은 이미 끝나 있다. 문서가 그렇게 적고 있다.
 * <blockquote><b>{@code subject} 는 여기서 이미 {@code value_en} 이 나온다.</b>
 * 따로 번역할 필요 없다</blockquote>
 *
 * <p>지금 화면에는 되묻기 흐름이 없다. 프롬프트 한 줄을 받아 바로 생성한다. 그 화면에
 * 맞는 최소 경로가 parse 다 — <b>되묻기가 붙으면 그때 classify·assemble 을 더한다.</b>
 * 그때도 이 어댑터는 그대로 두고 부르는 쪽만 바뀐다.
 *
 * <p>LLM 을 타므로 몇 초 걸린다(문서 실측 전 체인 4.0초). 생성 자체가 2~9초라 감당할 만하다.
 */
@Component
class CoachPromptTranslationAdapter implements PromptTranslationPort {

	private static final Logger log = LoggerFactory.getLogger(CoachPromptTranslationAdapter.class);

	private final CoachProxyClient coach;
	private final ObjectMapper objectMapper;

	CoachPromptTranslationAdapter(CoachProxyClient coach, ObjectMapper objectMapper) {
		this.coach = coach;
		this.objectMapper = objectMapper;
	}

	@Override
	public Optional<String> toEnglish(String korean) {
		JsonNode body = objectMapper.createObjectNode().put("text", korean);
		JsonNode parsed;
		try {
			parsed = coach.post("/coach/parse", body, true);
		} catch (RuntimeException exception) {
			// ollama 가 죽었거나 느리다. **던지지 않는다** — 부르는 쪽이 원문으로 갈지 정한다.
			log.warn("프롬프트 번역 실패 — coach.parse", exception);
			return Optional.empty();
		}

		// axes.subject.value_en. 문서 §3-① 의 실물 JSON 그대로다.
		JsonNode subject = parsed == null ? null : parsed.path("axes").path("subject");
		String english = subject == null ? null : subject.path("value_en").asString(null);
		if (english == null || english.isBlank()) {
			// level 0 이면 주제를 못 뽑은 것이다. 지어내지 않는다.
			log.warn("coach.parse 가 subject.value_en 을 주지 않았다");
			return Optional.empty();
		}
		return Optional.of(english.trim());
	}
}
