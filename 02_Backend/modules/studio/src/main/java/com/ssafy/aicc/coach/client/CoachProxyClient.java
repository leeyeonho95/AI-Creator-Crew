package com.ssafy.aicc.coach.client;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.coach.config.CoachProperties;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.adapter.GpuQueueProbe;
import com.ssafy.aicc.studio.queue.GpuProbeResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * AI 서버의 {@code /coach/*} 를 <b>큐로</b> 부른다(`docs/코칭_큐전환_계획.md`).
 *
 * <p><b>왜 HTTP 가 아닌가.</b> 코칭은 Ollama({@code qwen2.5:7b})를 타는데 그 모델은
 * <b>GPU 서버에 있다.</b> EC2 의 {@code ml} 컨테이너에는 없고, EC2 → GPU 방향은 교육망이
 * 막았다. 통신은 <b>GPU 가 EC2 의 큐에서 꺼내 가는</b> 방향뿐이다.
 *
 * <p>실제로 그래서 터졌다 — {@code http://ml:8000/coach/parse} 를 부르면 그쪽이
 * {@code localhost:11434} 로 Ollama 를 찾다 {@code Connection refused} 로 502 를 냈고,
 * 화면에는 「AI 서버가 응답하지 않습니다」가 떴다.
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

	/**
	 * HTTP 경로 → 큐 작업 타입. 정본은 {@code 05_ML/worker/routes.py} 의 {@code ROUTES} 다.
	 *
	 * <p><b>경로는 하이픈, 타입은 밑줄이다</b> — {@code /coach/subject-count} 와
	 * {@code coach.subject_count}. 눈으로는 잘 안 보이는 차이라 여기 한 곳에 모아 둔다.
	 */
	private static final Map<String, String> QUEUE_TYPES = Map.of(
			"/coach/parse", "coach.parse",
			"/coach/classify", "coach.classify",
			"/coach/subject-count", "coach.subject_count",
			"/coach/subject-ask", "coach.subject_ask",
			"/coach/compose", "coach.compose",
			"/coach/assemble", "coach.assemble");

	private final GpuQueueProbe queue;
	private final ObjectMapper objectMapper;
	private final CoachProperties properties;

	public CoachProxyClient(
			GpuQueueProbe queue, ObjectMapper objectMapper, CoachProperties properties) {
		this.queue = queue;
		this.objectMapper = objectMapper;
		this.properties = properties;
	}

	/**
	 * {@code GET /coach/taxonomy}. LLM 을 타지 않는다.
	 *
	 * <p>큐 타입은 {@code meta.taxonomy} 다 — 워커가 {@code params} 로 부치므로 본문이 아니라
	 * 쿼리스트링이 된다({@code routes.py} 의 세 번째 칸).
	 */
	public JsonNode taxonomy(String category) {
		Map<String, Object> payload = new LinkedHashMap<>();
		if (category != null && !category.isBlank()) {
			payload.put("category", category);
		}
		return send("/coach/taxonomy", "meta.taxonomy", payload);
	}

	/**
	 * {@code POST /coach/*}.
	 *
	 * @param llm 쓰이지 않는다. HTTP 였을 때 시간 제한을 가르던 값이고, 큐는 한 값을 쓴다 —
	 *            부르는 쪽 일곱 군데를 고치지 않으려고 자리만 남겨 둔다
	 */
	public JsonNode post(String path, JsonNode body, boolean llm) {
		String type = QUEUE_TYPES.get(path);
		if (type == null) {
			// 표에 없는 경로다. 배포 불일치이므로 삼키지 않는다.
			log.error("큐 타입을 모르는 코칭 경로입니다 path={}", path);
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버 설정이 올바르지 않습니다.");
		}
		// 본문이 없으면 pydantic 이 422 를 준다. 빈 객체로 맞춰 준다.
		Map<String, Object> payload = body == null || body.isNull() ? Map.of() : asMap(body);
		return send(path, type, payload);
	}

	/**
	 * 화면이 보낸 본문을 그대로 큐 페이로드로 옮긴다.
	 *
	 * <p><b>키를 손대지 않는다.</b> {@code instruction_ko}·{@code prev_prompt} 처럼
	 * 스네이크케이스가 그대로 나가야 한다 — 우리 규약(카멜케이스)에 맞추면 ML 이 못 읽는다.
	 */
	@SuppressWarnings("unchecked")
	private Map<String, Object> asMap(JsonNode body) {
		return objectMapper.treeToValue(body, Map.class);
	}

	private JsonNode send(String path, String type, Map<String, Object> payload) {
		GpuProbeResult result = queue.roundTrip(type, payload, properties.queueTimeout());

		if (!result.replied()) {
			// 회신이 없다. 터널이 끊겼거나 워커가 내려갔다. 메시지는 TTL 로 사라진다.
			log.warn("AI 가이드 회신 없음 path={} type={} {}ms", path, type, result.elapsedMs());
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버가 응답하지 않습니다.");
		}
		if (!result.succeeded()) {
			throw fromQueueError(path, type, result);
		}
		if (result.result() == null) {
			// success 인데 몸통이 없다. 화면은 키를 꺼내 쓰므로 여기서 멈추는 편이 낫다.
			log.error("AI 가이드 응답이 비어 있습니다 path={}", path);
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버 응답을 읽지 못했습니다.");
		}
		return objectMapper.valueToTree(result.result());
	}

	/**
	 * 큐 회신에는 HTTP 상태가 없다. {@code error_code} 를 화면이 아는 모양으로 옮긴다.
	 *
	 * <p>코드 목록은 {@code 05_ML/worker/consume.py} 의 「오류 어휘」다.
	 */
	private static BusinessException fromQueueError(String path, String type, GpuProbeResult result) {
		String code = result.errorCode();
		if ("BAD_REQUEST".equals(code)) {
			// 사용자가 보낸 값이 틀렸다. 그대로 400 으로 내린다.
			return new BusinessException(CommonErrorCode.INVALID_REQUEST, "AI 서버가 요청을 거절했습니다.");
		}
		if ("UNSUPPORTED_TYPE".equals(code)) {
			// 워커의 ROUTES 에 없는 타입이다. **배포 불일치**라 사용자가 할 수 있는 일이 없다.
			log.error("워커가 모르는 작업 종류입니다 — 배포를 맞출 것 type={} message={}",
					type, result.message());
			return new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버 설정이 올바르지 않습니다.");
		}
		log.warn("AI 가이드 오류 회신 path={} type={} code={} message={}",
				path, type, code, result.message());
		return new BusinessException(
				CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "AI 서버가 응답하지 않습니다.");
	}
}
