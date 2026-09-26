package com.ssafy.aicc.studio.adapter;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.GpuJobResult;
import com.ssafy.aicc.studio.application.StudioResultService;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * `gpu_result_queue` 소비(계약: `05_ML/worker/README.md` 4절).
 *
 * <p><b>ack는 DB 커밋 뒤에 난다.</b> 컨테이너 기본 AUTO 모드는 리스너 메서드가 정상 반환한
 * 뒤에 ack하고, 이 메서드 안에서 트랜잭션이 커밋되므로 순서가 보장된다. 수동 ack 배선을
 * 따로 두지 않는 이유가 이것이다.
 *
 * <p><b>실패해도 requeue 하지 않는다.</b> 같은 메시지가 영원히 돌며 GPU를 먹는다. 워커도 같은
 * 판단을 하고 있다. 대신 잡은 리퍼가 데드라인에 내리므로 홀드가 새지 않는다.
 * (`spring.rabbitmq.listener.simple.default-requeue-rejected=false`)
 *
 * <p><b>한 프로세스만 켠다</b>(`aicc.studio.result-listener.enabled`, MSA 5단계). app 과 studio-service 가 같이 켜면
 * 결과 메시지를 나눠 가져가 두 곳에서 등록이 돈다. MSA 스택에서는 app 쪽을 끈다.
 */
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
		prefix = "aicc.studio.result-listener", name = "enabled", havingValue = "true", matchIfMissing = true)
class StudioResultListener {

	private static final Logger log = LoggerFactory.getLogger(StudioResultListener.class);

	private final StudioResultService resultService;
	private final ObjectMapper objectMapper;

	StudioResultListener(StudioResultService resultService, ObjectMapper objectMapper) {
		this.resultService = resultService;
		this.objectMapper = objectMapper;
	}

	@RabbitListener(queues = "${aicc.studio.queue.result-queue}")
	void onResult(byte[] body) {
		GpuJobResult result;
		try {
			result = parse(body);
		} catch (JacksonException | IllegalArgumentException exception) {
			// 우리가 읽을 수 없는 메시지다. 되돌려도 같은 결과이므로 버린다.
			log.error("생성 결과를 읽지 못했습니다: {}", new String(body, java.nio.charset.StandardCharsets.UTF_8),
					exception);
			throw new AmqpRejectAndDontRequeueException("생성 결과 파싱 실패", exception);
		}
		resultService.apply(result);
	}

	private GpuJobResult parse(byte[] body) {
		JsonNode node = objectMapper.readTree(body);
		String jobId = text(node, "job_id");
		if (jobId == null) {
			throw new IllegalArgumentException("job_id 가 없습니다");
		}
		boolean success = "success".equals(text(node, "status"));
		JsonNode result = node.get("result");
		JsonNode image = firstImage(result);
		return new GpuJobResult(
				UUID.fromString(jobId),
				success,
				text(node, "error_code"),
				text(node, "message"),
				image == null ? null : text(image, "object_key"),
				integer(image, "width"),
				integer(image, "height"),
				image == null || image.get("seed") == null || image.get("seed").isNull()
						? null : image.get("seed").asLong(),
				// README 4절은 봉투 최상위에, 5절 예시는 result 안에 둔다. 둘 다 본다.
				integer(node, "elapsed_ms") != null ? integer(node, "elapsed_ms") : integer(result, "elapsed_ms"));
	}

	/** `result.images[0]`. 실패 회신은 `result` 가 null이다. */
	private static JsonNode firstImage(JsonNode result) {
		if (result == null || result.isNull()) {
			return null;
		}
		JsonNode images = result.get("images");
		if (images == null || !images.isArray() || images.isEmpty()) {
			return null;
		}
		return images.get(0);
	}

	private static String text(JsonNode node, String field) {
		if (node == null) {
			return null;
		}
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asText();
	}

	private static Integer integer(JsonNode node, String field) {
		if (node == null) {
			return null;
		}
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? null : value.asInt();
	}
}
