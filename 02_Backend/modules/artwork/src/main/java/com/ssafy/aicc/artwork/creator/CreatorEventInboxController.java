package com.ssafy.aicc.artwork.creator;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * artwork-service 의 Identity 이벤트 수신부 — 창작자 읽기 모델을 갱신한다(MSA 3b, §6.3 B2 inbox).
 *
 * <p>app 에는 같은 경로의 사용자 읽기 모델 수신부가 있으므로 여기서는 켜지 않는다
 * ({@code aicc.artwork.identity-inbox.enabled}, artwork-service 만 true). app 안의 창작자 읽기 모델은
 * {@link CreatorProfileProjection} 이 로컬로 받는다.
 *
 * <p>키는 여기서 본다(필터·원본 URI 접두사로 막지 않는다). 본문은 키를 본 뒤에 해석한다. 새로 반영했거나 이미
 * 받은 이벤트면 200, 계약을 어긴 이벤트면 400(보내는 쪽이 FAILED 로 멈춘다).
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.artwork.identity-inbox", name = "enabled", havingValue = "true")
class CreatorEventInboxController {

	private static final Logger log = LoggerFactory.getLogger(CreatorEventInboxController.class);

	private final CreatorProfileProjection projection;
	private final ObjectMapper objectMapper;
	private final byte[] expectedKey;

	CreatorEventInboxController(
			CreatorProfileProjection projection,
			ObjectMapper objectMapper,
			@Value("${aicc.artwork.internal-api.key:}") String key
	) {
		this.projection = projection;
		this.objectMapper = objectMapper;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 창작자 이벤트 수신부가 모든 요청을 거절한다");
		}
	}

	@PostMapping("/internal/v1/identity-events")
	ApiResponse<Receipt> receive(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) String body
	) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		JsonNode envelope = parse(body);
		String eventId = text(envelope, "eventId");
		String eventType = text(envelope, "eventType");
		JsonNode payload = envelope.get("payload");
		CreatorProfileProjection.Snapshot snapshot =
				payload == null || !payload.isObject() ? null : projection.parse(payload.toString());
		if (eventId == null || eventId.isBlank() || eventId.length() > 160
				|| !CreatorProfileProjection.EVENT_TYPES.contains(eventType)
				|| envelope.path("schemaVersion").asInt(0) != 1
				|| !CreatorProfileProjection.valid(snapshot)
				|| !snapshot.userId().equals(text(envelope, "aggregateId"))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
		}
		return ApiResponse.of(new Receipt(eventId, projection.apply(eventId, eventType, snapshot)));
	}

	private JsonNode parse(String body) {
		if (body == null || body.isBlank()) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
		}
		try {
			JsonNode node = objectMapper.readTree(body);
			if (node == null || !node.isObject()) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
			}
			return node;
		} catch (JacksonException e) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
		}
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || !value.isString() ? null : value.asString();
	}

	/** @param applied 이번 이벤트로 읽기 모델이 바뀌었는가 */
	record Receipt(String eventId, boolean applied) {
	}
}
