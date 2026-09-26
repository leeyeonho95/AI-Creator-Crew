package com.ssafy.aicc.studio.adapter;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.queue.GpuProbeResult;
import com.ssafy.aicc.studio.queue.GpuQueueProperties;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * GPU 작업 큐를 한 번 왕복한다(계약: `05_ML/worker/README.md` 1·2·4절).
 *
 * <p>EC2 → GPU 방향이 교육망에서 막혀 있어 AI 서버를 HTTP로 부를 수 없다. 통신은
 * **GPU가 EC2의 큐에서 꺼내오는** 방향뿐이므로, 살아 있는지 확인하는 것조차 큐를 타야 한다.
 *
 * <p>회신은 `gpu_result_queue`가 아니라 <b>임시 응답 큐</b>로 받는다. 워커의 회신 로직이
 * `reply_to`를 결과 큐보다 먼저 보기 때문이다(`consume.py` `_publish`). 그래서 이 프로브는
 * 결과 큐를 건드리지 않고, 나중에 실제 소비자가 붙어도 남의 결과를 가져가지 않는다.
 * `RabbitTemplate.sendAndReceive`가 쓰는 direct reply-to가 그 임시 큐다.
 */
@Component
public class GpuQueueProbe {

	private final RabbitTemplate rabbitTemplate;
	private final ObjectMapper objectMapper;
	private final GpuQueueProperties properties;
	private final Clock clock;

	GpuQueueProbe(
			@Qualifier("gpuProbeRabbitTemplate") RabbitTemplate rabbitTemplate,
			ObjectMapper objectMapper,
			GpuQueueProperties properties,
			Clock clock
	) {
		this.rabbitTemplate = rabbitTemplate;
		this.objectMapper = objectMapper;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * @param type    `05_ML/worker/routes.py`에 있는 종류
	 * @param payload 종류별 본문. 계약의 정본은 05_ML의 HTTP 본문이다
	 */
	public GpuProbeResult roundTrip(String type, Map<String, Object> payload) {
		return roundTrip(type, payload, properties.probeTimeout());
	}

	/**
	 * 시간 제한을 지정해 왕복한다.
	 *
	 * <p>{@code probe-timeout}(5초)은 <b>살아 있는지 보는 용도</b>라 짧다. 코칭처럼 LLM 을
	 * 타는 호출은 그보다 오래 걸린다 — 모델이 내려가 있으면 올리는 시간까지 붙는다.
	 * 프로브 값을 늘리면 장애를 늦게 알아채므로 부르는 쪽이 자기 값을 준다.
	 *
	 * @param timeout 응답 대기. {@code deadline_at} 과 메시지 TTL 에도 같은 값이 들어가
	 *                우리가 포기한 요청을 GPU 가 태우지 않는다
	 */
	public GpuProbeResult roundTrip(String type, Map<String, Object> payload, java.time.Duration timeout) {
		String jobId = UUID.randomUUID().toString();
		long timeoutMs = timeout.toMillis();
		long startedAt = clock.millis();

		Message reply = rabbitTemplate.sendAndReceive(
				"", properties.jobQueue(), request(type, payload, jobId, startedAt + timeoutMs, timeoutMs));
		long elapsedMs = clock.millis() - startedAt;
		if (reply == null) {
			return GpuProbeResult.timedOut(jobId, elapsedMs);
		}
		return parse(reply, jobId, elapsedMs);
	}

	/**
	 * 기본 exchange로 발행하므로 routing key가 큐 이름이다. 큐는 선언하지 않는다.
	 *
	 * <p>{@code deadline_at}은 비워 두지 않는다. 터널이 한참 끊겼다 붙으면 밀린 메시지가
	 * 쏟아지는데, 시작 직전에 이 값을 보는 것이 GPU를 헛돌리지 않는 유일한 방어선이다.
	 * 우리가 이미 포기한 요청을 워커가 태우지 않게 응답 대기 시간과 같은 값을 준다.
	 *
	 * <p>메시지 TTL도 같이 건다. 포기한 프로브 메시지가 큐에 남아 다음 왕복의 앞을 막으면
	 * 살아 있는지 보려던 것이 오히려 줄을 만든다.
	 */
	private Message request(String type, Map<String, Object> payload, String jobId, long deadlineAt, long ttlMs) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("job_id", jobId);
		body.put("type", type);
		body.put("deadline_at", deadlineAt);
		body.put("payload", payload == null ? Map.of() : payload);

		MessageProperties messageProperties = new MessageProperties();
		messageProperties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		messageProperties.setContentEncoding("UTF-8");
		// 워커는 본문의 job_id가 없으면 correlation_id를 쓴다. 둘을 같은 값으로 맞춘다.
		messageProperties.setCorrelationId(jobId);
		messageProperties.setExpiration(String.valueOf(ttlMs));

		return new Message(objectMapper.writeValueAsBytes(body), messageProperties);
	}

	private GpuProbeResult parse(Message reply, String jobId, long elapsedMs) {
		try {
			JsonNode node = objectMapper.readTree(reply.getBody());
			return new GpuProbeResult(
					true,
					jobId,
					text(node, "status"),
					text(node, "error_code"),
					text(node, "message"),
					elapsedMs,
					node.has("result") && !node.get("result").isNull()
							? objectMapper.treeToValue(node.get("result"), Object.class)
							: null);
		} catch (JacksonException exception) {
			// 워커가 준 본문이 JSON이 아니다. 배포 불일치이므로 삼키지 않고 드러낸다.
			throw new IllegalStateException(
					"GPU 회신을 읽지 못했습니다: " + new String(reply.getBody(), java.nio.charset.StandardCharsets.UTF_8),
					exception);
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}
}
