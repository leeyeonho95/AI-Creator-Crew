package com.ssafy.aicc.studio.adapter;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.GpuJobPublisher;
import com.ssafy.aicc.studio.queue.GpuJobType;
import com.ssafy.aicc.studio.queue.GpuQueueProperties;

import tools.jackson.databind.ObjectMapper;

/**
 * 작업 큐 발행(계약: `05_ML/worker/README.md` 2절).
 *
 * <p>기본 exchange로 보내므로 routing key가 큐 이름이다. <b>큐를 선언하지 않는다</b> —
 * 소유자는 EC2이고, 이미 있는 큐를 인자가 다른 채로 재선언하면 406 PRECONDITION_FAILED가 나
 * 워커의 재접속 루프가 영원히 돈다.
 */
@Component
class AmqpGpuJobPublisher implements GpuJobPublisher {

	private final RabbitTemplate rabbitTemplate;
	private final ObjectMapper objectMapper;
	private final GpuQueueProperties properties;
	private final Clock clock;

	AmqpGpuJobPublisher(
			RabbitTemplate rabbitTemplate,
			ObjectMapper objectMapper,
			GpuQueueProperties properties,
			Clock clock
	) {
		this.rabbitTemplate = rabbitTemplate;
		this.objectMapper = objectMapper;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void publishGenerate(GenerateJobMessage message) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("prompt", message.prompt());
		payload.put("negative_prompt", message.negativePrompt());
		payload.put("model_id", message.modelId());
		payload.put("aspect", message.aspect());
		payload.put("resolution", message.resolution());
		payload.put("seed", message.seed());
		/* **있을 때만 넣는다.** 05_ML 은 빈 문자열을 「없음」으로 읽지만(`init_key: str = ""`),
		   워커가 버전이 갈릴 수 있어 모르는 키를 늘 보내지 않는 쪽이 안전하다.
		   b64 는 절대 여기로 안 온다 — 큐가 수 MB 를 들고 있게 된다 */
		if (message.initKey() != null && !message.initKey().isBlank()) {
			payload.put("init_key", message.initKey());
		}

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("job_id", message.jobId());
		body.put("type", GpuJobType.GENERATE);
		body.put("deadline_at", message.deadlineAt().toEpochMilli());
		body.put("output_key", message.outputKey());
		body.put("payload", payload);

		rabbitTemplate.send("", properties.jobQueue(), toMessage(body, message));
	}

	private Message toMessage(Map<String, Object> body, GenerateJobMessage message) {
		MessageProperties properties = new MessageProperties();
		properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		properties.setContentEncoding("UTF-8");
		// 워커는 본문 job_id 가 없으면 correlation_id 를 쓴다. 둘을 같은 값으로 맞춘다.
		properties.setCorrelationId(message.jobId());
		// 브로커가 재시작해도 남아야 한다. 터널이 끊긴 동안 쌓이는 것이 정상 동작이다.
		properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
		// 데드라인까지 남은 시간만 살린다. 지난 메시지를 브로커가 들고 있을 이유가 없다.
		long remaining = Duration.between(clock.instant(), message.deadlineAt()).toMillis();
		properties.setExpiration(String.valueOf(Math.max(1, remaining)));
		return new Message(objectMapper.writeValueAsBytes(body), properties);
	}
}
