package com.ssafy.aicc.userprofile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.userprofile.UserProfileProjection.ProfileSnapshot;

/**
 * Identity 이벤트 수신부 — 사용자 읽기 모델을 갱신한다(MSA 2b단계, §6.3 B2 inbox).
 *
 * <p><b>키는 여기서 본다</b>(필터·원본 URI 접두사로 막지 않는다). 키가 설정되지 않은 실행에서는 모든 요청을
 * 거절한다 — 기동은 막지 않는다. Gateway 는 {@code /internal/**} 을 막으므로 사설망에서만 온다.
 *
 * <p>응답: 새로 반영했거나 이미 받은 이벤트면 200(보내는 쪽이 DELIVERED 로 적는다), 계약을 어긴 이벤트면
 * 400(다시 보내도 같으니 보내는 쪽이 FAILED 로 멈춘다).
 */
@RestController
class IdentityEventInboxController {

	private static final Logger log = LoggerFactory.getLogger(IdentityEventInboxController.class);

	private final UserProfileProjection projection;
	private final ObjectMapper objectMapper;
	private final byte[] expectedKey;

	IdentityEventInboxController(
			UserProfileProjection projection,
			ObjectMapper objectMapper,
			@Value("${AICC_SERVICE_INTERNAL_KEY:}") String key
	) {
		this.projection = projection;
		this.objectMapper = objectMapper;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 Identity 이벤트 수신부가 모든 요청을 거절한다");
		}
	}

	/** 본문은 키를 본 뒤에 해석한다. 키 없는 요청에는 본문 모양과 상관없이 401 이다 */
	@PostMapping("/internal/v1/identity-events")
	ApiResponse<Receipt> receive(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) String body
	) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		Envelope envelope = parse(body);
		if (envelope == null || envelope.eventId() == null || envelope.eventId().isBlank()
				|| envelope.eventId().length() > 160
				|| !UserProfileProjection.EVENT_TYPES.contains(envelope.eventType())
				|| envelope.schemaVersion() != 1
				|| !UserProfileProjection.valid(envelope.payload())
				|| !envelope.payload().userId().equals(envelope.aggregateId())) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
		}
		boolean applied = projection.apply(envelope.eventId(), envelope.eventType(), envelope.payload());
		return ApiResponse.of(new Receipt(envelope.eventId(), applied));
	}

	private Envelope parse(String body) {
		if (body == null || body.isBlank()) {
			return null;
		}
		try {
			return objectMapper.readValue(body, Envelope.class);
		} catch (JacksonException e) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid identity event");
		}
	}

	/** 상위 설계 §6 envelope. {@code occurredAt}·{@code traceId} 는 추적용이라 반영에 쓰지 않는다 */
	record Envelope(String eventId, String eventType, int schemaVersion, String occurredAt, String aggregateId,
			String traceId, ProfileSnapshot payload) {
	}

	/** @param applied 이번 이벤트로 읽기 모델이 바뀌었는가. 이미 받았거나 더 새 버전이 있어 버렸으면 false */
	record Receipt(String eventId, boolean applied) {
	}
}
