package com.ssafy.aicc.studio.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import com.ssafy.aicc.studio.queue.GpuJobType;
import com.ssafy.aicc.studio.queue.GpuProbeResult;
import com.ssafy.aicc.studio.queue.GpuQueueProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 큐 왕복 프로브의 메시지 계약(`05_ML/worker/README.md` 2·4절).
 *
 * <p>브로커는 띄우지 않는다. 진짜 왕복은 GPU 워커가 붙어 있어야 확인되고 CI에는 없다.
 * 여기서 지키는 것은 <b>우리가 무엇을 보내고 회신을 어떻게 읽는가</b>다 — 필드 이름이 하나만
 * 어긋나도 워커는 `UNSUPPORTED_TYPE`이나 `BAD_REQUEST`로 돌려준다.
 */
class GpuQueueProbeTests {

	private static final Instant NOW = Instant.parse("2026-09-18T07:00:00Z");
	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private RabbitTemplate rabbitTemplate;
	private ObjectMapper objectMapper;
	private GpuQueueProbe probe;

	@BeforeEach
	void setUp() {
		rabbitTemplate = mock(RabbitTemplate.class);
		objectMapper = new ObjectMapper();
		probe = new GpuQueueProbe(
				rabbitTemplate,
				objectMapper,
				new GpuQueueProperties("gpu_queue", "gpu_result_queue", TIMEOUT),
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	/** 기본 exchange로 발행해야 routing key가 큐 이름으로 먹는다. */
	@Test
	void publishesToTheJobQueueThroughTheDefaultExchange() {
		probe.roundTrip(GpuJobType.HEALTH, Map.of());

		ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
		org.mockito.Mockito.verify(rabbitTemplate).sendAndReceive(eq(""), eq("gpu_queue"), captor.capture());
		assertThat(captor.getValue().getMessageProperties().getContentType())
				.isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
	}

	/** 워커가 읽는 네 필드. 이름은 snake_case다. */
	@Test
	void sendsTheFieldsTheWorkerReads() {
		probe.roundTrip(GpuJobType.MODELS, Map.of());

		JsonNode body = sentBody();
		assertThat(body.get("type").asText()).isEqualTo("meta.models");
		assertThat(body.get("job_id").asText()).isNotBlank();
		assertThat(body.has("deadline_at")).isTrue();
		assertThat(body.get("payload").isObject()).isTrue();
	}

	/**
	 * `deadline_at`은 응답 대기 시간과 같은 시점이다. 우리가 이미 포기한 요청을 워커가
	 * GPU로 태우지 않게 하는 유일한 방어선이라 비워 두면 안 된다.
	 */
	@Test
	void setsTheDeadlineToTheMomentItStopsWaiting() {
		probe.roundTrip(GpuJobType.HEALTH, Map.of());

		assertThat(sentBody().get("deadline_at").asLong())
				.isEqualTo(NOW.plus(TIMEOUT).toEpochMilli());
	}

	/** 포기한 메시지가 큐에 남아 다음 왕복 앞을 막지 않도록 TTL을 건다. */
	@Test
	void expiresTheMessageSoAbandonedProbesDoNotQueueUp() {
		probe.roundTrip(GpuJobType.HEALTH, Map.of());

		assertThat(sentMessage().getMessageProperties().getExpiration())
				.isEqualTo(String.valueOf(TIMEOUT.toMillis()));
	}

	/** 워커는 본문 job_id가 없으면 correlation_id를 쓴다. 둘이 같아야 결과를 짝지을 수 있다. */
	@Test
	void keepsTheCorrelationIdEqualToTheJobId() {
		probe.roundTrip(GpuJobType.HEALTH, Map.of());

		assertThat(sentMessage().getMessageProperties().getCorrelationId())
				.isEqualTo(sentBody().get("job_id").asText());
	}

	/** 회신이 없으면 예외가 아니라 "응답 없음"이다. 워커가 안 떠 있는 것은 흔한 상태다. */
	@Test
	void reportsNoReplyInsteadOfFailing() {
		when(rabbitTemplate.sendAndReceive(anyString(), anyString(), any(Message.class))).thenReturn(null);

		GpuProbeResult result = probe.roundTrip(GpuJobType.HEALTH, Map.of());

		assertThat(result.replied()).isFalse();
		assertThat(result.succeeded()).isFalse();
		assertThat(result.jobId()).isNotBlank();
	}

	@Test
	void readsTheResultBodyOnSuccess() {
		reply("""
				{"job_id":"j-1","type":"meta.models","status":"success",
				 "result":[{"id":"sdxl-base","priceToken":3}],
				 "error_code":null,"message":null,"elapsed_ms":12}
				""");

		GpuProbeResult result = probe.roundTrip(GpuJobType.MODELS, Map.of());

		assertThat(result.succeeded()).isTrue();
		assertThat(result.result()).asInstanceOf(
				org.assertj.core.api.InstanceOfAssertFactories.list(Object.class)).hasSize(1);
		assertThat(((Map<?, ?>) ((List<?>) result.result()).get(0)).get("id")).isEqualTo("sdxl-base");
	}

	/** 실패는 결과로 온다. 워커는 재배달하지 않으므로 여기서 코드를 읽어야 한다. */
	@Test
	void readsTheErrorCodeOnFailure() {
		reply("""
				{"job_id":"j-2","type":"ops.health","status":"error","result":null,
				 "error_code":"SD_UNAVAILABLE","message":"생성 서버가 안 떴습니다","elapsed_ms":3}
				""");

		GpuProbeResult result = probe.roundTrip(GpuJobType.HEALTH, Map.of());

		assertThat(result.replied()).isTrue();
		assertThat(result.succeeded()).isFalse();
		assertThat(result.errorCode()).isEqualTo("SD_UNAVAILABLE");
		assertThat(result.message()).isEqualTo("생성 서버가 안 떴습니다");
		assertThat(result.result()).isNull();
	}

	private void reply(String json) {
		when(rabbitTemplate.sendAndReceive(anyString(), anyString(), any(Message.class)))
				.thenReturn(new Message(json.getBytes(StandardCharsets.UTF_8), new MessageProperties()));
	}

	private Message sentMessage() {
		ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
		org.mockito.Mockito.verify(rabbitTemplate).sendAndReceive(anyString(), anyString(), captor.capture());
		return captor.getValue();
	}

	private JsonNode sentBody() {
		return objectMapper.readTree(sentMessage().getBody());
	}
}
