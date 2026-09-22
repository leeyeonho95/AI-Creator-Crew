package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.coach.client.CoachProxyClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.studio.adapter.GpuQueueProbe;
import com.ssafy.aicc.studio.queue.GpuProbeResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 코칭이 <b>큐로</b> 나가는지(`docs/코칭_큐전환_계획.md`).
 *
 * <p><b>이게 없어서 생긴 일.</b> {@code CoachProxyClient} 가 {@code http://ml:8000} 을 직접
 * 불렀는데, 코칭은 Ollama({@code qwen2.5:7b})를 타고 그 모델은 <b>GPU 서버에 있다.</b>
 * EC2 의 {@code ml} 컨테이너에는 없어서 {@code Connection refused} → 502 → 화면에
 * 「AI 서버가 응답하지 않습니다」가 떴다. EC2 → GPU 방향은 교육망이 막아 HTTP 로는 길이 없다.
 *
 * <p>{@link CoachProxyApiTests} 는 <b>컨트롤러</b>가 무엇을 넘기는지를 본다.
 * 여기서는 <b>클라이언트</b>가 큐에 무엇을 싣는지를 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CoachQueueProxyTests {

	@Autowired
	private CoachProxyClient client;

	@Autowired
	private ObjectMapper objectMapper;

	@MockitoBean
	private GpuQueueProbe queue;

	/** 경로가 큐 타입으로 옮겨진다. <b>경로는 하이픈, 타입은 밑줄이다.</b> */
	@Test
	void mapsEveryCoachPathToItsQueueType() {
		when(queue.roundTrip(any(), any(), any())).thenReturn(success("{}"));

		client.post("/coach/parse", json("{}"), true);
		client.post("/coach/classify", json("{}"), true);
		client.post("/coach/subject-count", json("{}"), true);
		client.post("/coach/subject-ask", json("{}"), true);
		client.post("/coach/compose", json("{}"), true);
		client.post("/coach/assemble", json("{}"), false);

		ArgumentCaptor<String> types = ArgumentCaptor.forClass(String.class);
		verify(queue, org.mockito.Mockito.times(6)).roundTrip(types.capture(), any(), any());
		assertThat(types.getAllValues()).containsExactly(
				"coach.parse", "coach.classify", "coach.subject_count",
				"coach.subject_ask", "coach.compose", "coach.assemble");
	}

	/**
	 * 본문 키를 손대지 않는다.
	 *
	 * <p>{@code instruction_ko}·{@code prev_prompt} 가 스네이크케이스 그대로 나가야 한다 —
	 * 우리 규약(카멜케이스)에 맞추면 ML 의 pydantic 이 못 읽는다.
	 */
	@Test
	void forwardsTheBodyKeysUntouched() {
		when(queue.roundTrip(any(), any(), any())).thenReturn(success("{}"));

		client.post("/coach/compose",
				json("{\"instruction_ko\":\"좀 더 밝게\",\"prev_prompt\":\"A photograph\"}"), true);

		assertThat(captured()).containsEntry("instruction_ko", "좀 더 밝게")
				.containsEntry("prev_prompt", "A photograph");
	}

	/** {@code taxonomy} 는 {@code meta.taxonomy} 다. 워커가 쿼리스트링으로 부친다. */
	@Test
	void sendsTaxonomyAsAMetaJob() {
		when(queue.roundTrip(any(), any(), any())).thenReturn(success("{\"order\":[\"style\"]}"));

		JsonNode body = client.taxonomy("person");

		assertThat(body.path("order").get(0).asString()).isEqualTo("style");
		verify(queue).roundTrip(eq("meta.taxonomy"), any(), any());
		assertThat(captured()).containsEntry("category", "person");
	}

	/** 카테고리를 안 주면 칸을 아예 비운다. 빈 문자열을 실으면 ML 이 그걸 찾는다. */
	@Test
	void omitsTheCategoryWhenItIsNotGiven() {
		when(queue.roundTrip(any(), any(), any())).thenReturn(success("{}"));

		client.taxonomy(null);

		assertThat(captured()).doesNotContainKey("category");
	}

	/** 응답 본문을 그대로 올린다. 키 하나만 바뀌어도 화면 타입이 깨진다. */
	@Test
	void passesTheAnswerThroughUntouched() {
		when(queue.roundTrip(any(), any(), any())).thenReturn(success("""
				{"axes":{"subject":{"value_ko":"여자","value_en":"a woman","subject_count":1}}}"""));

		JsonNode body = client.post("/coach/parse", json("{}"), true);

		assertThat(body.path("axes").path("subject").path("value_en").asString()).isEqualTo("a woman");
		assertThat(body.path("axes").path("subject").path("subject_count").asInt()).isEqualTo(1);
	}

	/** 회신이 없으면 503 이다. 터널이 끊겼거나 워커가 내려간 경우다. */
	@Test
	void reportsServiceUnavailableWhenNobodyAnswers() {
		when(queue.roundTrip(any(), any(), any()))
				.thenReturn(GpuProbeResult.timedOut("j1", 30_000));

		assertThatThrownBy(() -> client.post("/coach/parse", json("{}"), true))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("응답하지 않습니다");
	}

	/** 워커가 {@code BAD_REQUEST} 를 주면 400 이다 — 사용자가 보낸 값이 틀린 것이다. */
	@Test
	void translatesBadRequestFromTheWorker() {
		when(queue.roundTrip(any(), any(), any()))
				.thenReturn(new GpuProbeResult(true, "j1", "error", "BAD_REQUEST", "잘못된 본문", 40, null));

		assertThatThrownBy(() -> client.post("/coach/parse", json("{}"), true))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("거절했습니다");
	}

	/**
	 * {@code UNSUPPORTED_TYPE} 은 <b>배포 불일치</b>다.
	 *
	 * <p>워커의 {@code ROUTES} 에 없는 타입을 보냈다는 뜻이다. 실제로 {@code coach.compose} 와
	 * {@code coach.subject_ask} 가 표에 빠져 있었다.
	 */
	@Test
	void treatsUnsupportedTypeAsADeploymentMismatch() {
		when(queue.roundTrip(any(), any(), any()))
				.thenReturn(new GpuProbeResult(true, "j1", "error", "UNSUPPORTED_TYPE", "모르는 종류", 12, null));

		assertThatThrownBy(() -> client.post("/coach/compose", json("{}"), true))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("설정이 올바르지 않습니다");
	}

	/** 표에 없는 경로는 큐에 싣지 않는다. 우리 쪽 배포 불일치라 드러낸다. */
	@Test
	void refusesAPathThatHasNoQueueType() {
		assertThatThrownBy(() -> client.post("/coach/nope", json("{}"), true))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("설정이 올바르지 않습니다");
	}

	/**
	 * 스튜디오의 {@code probe-timeout}(5초)이 아니라 코칭 값을 쓴다.
	 *
	 * <p>프로브는 살아 있는지 보는 용도라 짧아야 장애를 빨리 안다. 코칭은 모델이 내려가
	 * 있으면 올리는 시간이 붙는다.
	 */
	@Test
	void usesTheCoachTimeoutNotTheProbeOne() {
		when(queue.roundTrip(any(), any(), any())).thenReturn(success("{}"));

		client.post("/coach/parse", json("{}"), true);

		ArgumentCaptor<Duration> timeout = ArgumentCaptor.forClass(Duration.class);
		verify(queue).roundTrip(any(), any(), timeout.capture());
		assertThat(timeout.getValue()).isGreaterThan(Duration.ofSeconds(5));
	}

	// ── 거들기 ────────────────────────────────────────────────

	@SuppressWarnings("unchecked")
	private Map<String, Object> captured() {
		ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
		verify(queue).roundTrip(any(), payload.capture(), any());
		return payload.getValue();
	}

	private GpuProbeResult success(String rawResult) {
		Object result = objectMapper.readValue(rawResult, Object.class);
		return new GpuProbeResult(true, "j1", "success", null, null, 700, result);
	}

	private JsonNode json(String raw) {
		return objectMapper.readTree(raw);
	}
}
