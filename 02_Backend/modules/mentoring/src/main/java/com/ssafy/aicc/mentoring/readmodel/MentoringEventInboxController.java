package com.ssafy.aicc.mentoring.readmodel;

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
 * mentoring-service 의 Identity 이벤트 수신부 → 회원 읽기 모델(6단계 정책 2). app 에는 같은 경로의 사용자 읽기 모델 수신부가 있고
 * 같은 프로세스의 Identity 가 바로 넣어 주므로 여기는 켜지 않는다({@code aicc.mentoring.event-inbox.enabled}, mentoring-service 만
 * true).
 *
 * <p>키는 여기서 본다. 본문은 키를 본 뒤에 해석한다. 새로 반영했거나 이미 받은 이벤트면 200, 계약을 어긴 이벤트면 400(보내는 쪽이
 * FAILED 로 멈춘다).
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.mentoring.event-inbox", name = "enabled", havingValue = "true")
class MentoringEventInboxController {

	private static final Logger log = LoggerFactory.getLogger(MentoringEventInboxController.class);

	private final MentoringMemberProjection members;
	private final ObjectMapper objectMapper;
	private final byte[] expectedKey;

	MentoringEventInboxController(
			MentoringMemberProjection members,
			ObjectMapper objectMapper,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key
	) {
		this.members = members;
		this.objectMapper = objectMapper;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 Mentoring 이벤트 수신부가 모든 요청을 거절한다");
		}
	}

	@PostMapping("/internal/v1/identity-events")
	ApiResponse<Receipt> identityEvent(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) String body
	) {
		requireKey(key);
		JsonNode envelope = envelope(body);
		String eventId = text(envelope, "eventId");
		String eventType = text(envelope, "eventType");
		JsonNode payload = envelope.get("payload");
		MentoringMemberProjection.Snapshot snapshot =
				payload == null || !payload.isObject() ? null : members.parse(payload.toString());
		if (eventId == null || eventId.isBlank() || eventId.length() > 160
				|| !MentoringMemberProjection.EVENT_TYPES.contains(eventType)
				|| envelope.path("schemaVersion").asInt(0) != 1
				|| !MentoringMemberProjection.valid(snapshot)
				|| !snapshot.userId().equals(text(envelope, "aggregateId"))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
		}
		return ApiResponse.of(new Receipt(eventId, members.apply(eventId, eventType, snapshot)));
	}

	private void requireKey(String key) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}

	private JsonNode envelope(String body) {
		if (body == null || body.isBlank()) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid event");
		}
		try {
			JsonNode node = objectMapper.readTree(body);
			if (node == null || !node.isObject()) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid event");
			}
			return node;
		} catch (JacksonException e) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid event");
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
