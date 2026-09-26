package com.ssafy.aicc.studio.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import com.ssafy.aicc.studio.application.GpuJobPublisher.GenerateJobMessage;
import com.ssafy.aicc.studio.queue.GpuQueueProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 발행 메시지의 <b>바이트와 AMQP 속성</b>(계약: `05_ML/worker/README.md` 2절).
 *
 * <p>`StudioGenerateApiTests` 는 포트로 넘어가는 record 만 본다. 그 위에서 키 이름을
 * `output_key` 대신 `outputKey` 로 쓰거나 `correlation_id` 를 빠뜨려도 잡히지 않는다 —
 * 워커는 그런 메시지에 `BAD_REQUEST` 로 답하고, 사용자는 토큰만 잡힌 채 실패를 본다.
 */
class AmqpGpuJobPublisherTests {

	private static final Instant NOW = Instant.parse("2026-09-20T07:00:00Z");
	private static final Instant DEADLINE = NOW.plus(Duration.ofSeconds(90));

	private RabbitTemplate rabbitTemplate;
	private ObjectMapper objectMapper;
	private AmqpGpuJobPublisher publisher;

	@BeforeEach
	void setUp() {
		rabbitTemplate = mock(RabbitTemplate.class);
		objectMapper = new ObjectMapper();
		publisher = new AmqpGpuJobPublisher(
				rabbitTemplate,
				objectMapper,
				new GpuQueueProperties("gpu_queue", "gpu_result_queue", Duration.ofSeconds(5)),
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	/** 본문 키는 snake_case 다. 하나라도 어긋나면 워커가 못 읽는다. */
	@Test
	void writesTheBodyTheWorkerParses() {
		publisher.publishGenerate(message());

		JsonNode body = sentBody();
		assertThat(body.get("job_id").asText()).isEqualTo("3f2a8c1e-0000-4000-8000-000000000000");
		assertThat(body.get("type").asText()).isEqualTo("image.generate");
		assertThat(body.get("output_key").asText()).isEqualTo("works/42/cat.png");
		// epoch ms 다. ISO 문자열로 보내면 워커의 _expired 가 다르게 읽는다.
		assertThat(body.get("deadline_at").asLong()).isEqualTo(DEADLINE.toEpochMilli());
	}

	/**
	 * payload 는 05_ML 의 HTTP 본문과 같다. <b>치수·스텝·cfg 는 보내지 않는다</b> —
	 * AI 레지스트리가 정하며, 표가 두 곳에 있으면 한쪽만 고쳤을 때 티가 안 난다.
	 */
	@Test
	void sendsOnlyTheOptionsTheRegistryNeeds() {
		publisher.publishGenerate(message());

		JsonNode payload = sentBody().get("payload");
		assertThat(payload.get("prompt").asText()).isEqualTo("a watercolor cat");
		assertThat(payload.get("negative_prompt").asText()).isEmpty();
		assertThat(payload.get("model_id").asText()).isEqualTo("sdxl-base");
		assertThat(payload.get("aspect").asText()).isEqualTo("16:9");
		assertThat(payload.get("resolution").asInt()).isEqualTo(1024);
		assertThat(payload.get("seed").asLong()).isEqualTo(-1L);
		assertThat(payload.propertyNames()).containsExactlyInAnyOrder(
				"prompt", "negative_prompt", "model_id", "aspect", "resolution", "seed");
		assertThat(payload.has("width")).isFalse();
		assertThat(payload.has("steps")).isFalse();
		assertThat(payload.has("cfg_scale")).isFalse();
	}

	/** 기본 exchange 로 보내야 routing key 가 큐 이름으로 먹는다. 큐는 선언하지 않는다. */
	@Test
	void publishesToTheJobQueueThroughTheDefaultExchange() {
		publisher.publishGenerate(message());

		verify(rabbitTemplate).send(org.mockito.ArgumentMatchers.eq(""),
				org.mockito.ArgumentMatchers.eq("gpu_queue"),
				org.mockito.ArgumentMatchers.any(Message.class));
	}

	@Test
	void setsTheAmqpPropertiesTheContractRequires() {
		publisher.publishGenerate(message());

		MessageProperties properties = sent().getMessageProperties();
		assertThat(properties.getContentType()).isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
		// 워커는 본문 job_id 가 없으면 correlation_id 를 쓴다.
		assertThat(properties.getCorrelationId()).isEqualTo("3f2a8c1e-0000-4000-8000-000000000000");
		// 브로커가 재시작해도 남아야 한다. 터널이 끊긴 동안 쌓이는 것이 정상 동작이다.
		assertThat(properties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
		// 데드라인까지 남은 시간만 살린다. 지난 메시지를 브로커가 들고 있을 이유가 없다.
		assertThat(properties.getExpiration()).isEqualTo("90000");
	}

	/** 데드라인이 이미 지난 요청이 와도 만료가 음수가 되면 브로커가 거부한다. */
	@Test
	void neverSendsANonPositiveExpiration() {
		publisher.publishGenerate(new GenerateJobMessage(
				"3f2a8c1e-0000-4000-8000-000000000000", "works/42/cat.png", NOW.minusSeconds(10),
				"a watercolor cat", "", "sdxl-base", "16:9", 1024, -1L, ""));

		assertThat(sent().getMessageProperties().getExpiration()).isEqualTo("1");
	}

	private static GenerateJobMessage message() {
		return new GenerateJobMessage(
				"3f2a8c1e-0000-4000-8000-000000000000", "works/42/cat.png", DEADLINE,
				"a watercolor cat", "", "sdxl-base", "16:9", 1024, -1L, "");
	}

	private Message sent() {
		ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
		verify(rabbitTemplate).send(anyString(), anyString(), captor.capture());
		return captor.getValue();
	}

	private JsonNode sentBody() {
		return objectMapper.readTree(sent().getBody());
	}
}
