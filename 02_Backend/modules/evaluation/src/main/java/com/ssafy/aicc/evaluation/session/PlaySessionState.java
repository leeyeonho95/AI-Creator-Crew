package com.ssafy.aicc.evaluation.session;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.ssafy.aicc.evaluation.pairing.PlayMode;

/**
 * Redis 세션 Hash의 record 표현. 필드 이름은 Lua 스크립트가 읽는 Hash 필드와 같다.
 *
 * @param targetPairs null이면 "계속" 모드
 * @param dbSessionId 첫 pick에서 만든 play_sessions.id. 아직 없으면 null
 */
public record PlaySessionState(
		String sessionId,
		long userId,
		long styleTagId,
		PlayMode mode,
		Integer targetPairs,
		int donePairs,
		int issuedPairs,
		PlaySessionStatus status,
		Instant startedAt,
		Long dbSessionId
) {

	static final String FIELD_USER_ID = "userId";
	static final String FIELD_STYLE_TAG_ID = "styleTagId";
	static final String FIELD_MODE = "mode";
	static final String FIELD_TARGET_PAIRS = "targetPairs";
	static final String FIELD_DONE_PAIRS = "donePairs";
	static final String FIELD_ISSUED_PAIRS = "issuedPairs";
	static final String FIELD_STATUS = "status";
	static final String FIELD_STARTED_AT = "startedAt";
	static final String FIELD_DB_SESSION_ID = "dbSessionId";

	public PlaySessionState {
		if (sessionId == null || sessionId.isBlank()) {
			throw new IllegalArgumentException("sessionId must not be blank");
		}
		if (mode == null || status == null || startedAt == null) {
			throw new IllegalArgumentException("mode, status and startedAt must not be null");
		}
		if (targetPairs != null && targetPairs <= 0) {
			throw new IllegalArgumentException("targetPairs must be positive when present");
		}
		if (donePairs < 0 || issuedPairs < 0) {
			throw new IllegalArgumentException("counters must not be negative");
		}
	}

	/** 새 세션. ID는 UUID v4. */
	public static PlaySessionState start(long userId, long styleTagId, PlayMode mode, Integer targetPairs, Instant now) {
		return new PlaySessionState(
				UUID.randomUUID().toString(), userId, styleTagId, mode, targetPairs,
				0, 0, PlaySessionStatus.ACTIVE, now, null);
	}

	public boolean isActive() {
		return status == PlaySessionStatus.ACTIVE;
	}

	public boolean hasTarget() {
		return targetPairs != null;
	}

	/** 목표까지 남은 발급 수. 계속 모드면 {@link Integer#MAX_VALUE}. */
	public int remainingToIssue() {
		return targetPairs == null ? Integer.MAX_VALUE : Math.max(0, targetPairs - issuedPairs);
	}

	Map<String, String> toHash() {
		Map<String, String> hash = new LinkedHashMap<>();
		hash.put(FIELD_USER_ID, Long.toString(userId));
		hash.put(FIELD_STYLE_TAG_ID, Long.toString(styleTagId));
		hash.put(FIELD_MODE, mode.name());
		hash.put(FIELD_TARGET_PAIRS, targetPairs == null ? "" : Integer.toString(targetPairs));
		hash.put(FIELD_DONE_PAIRS, Integer.toString(donePairs));
		hash.put(FIELD_ISSUED_PAIRS, Integer.toString(issuedPairs));
		hash.put(FIELD_STATUS, status.name());
		hash.put(FIELD_STARTED_AT, Long.toString(startedAt.toEpochMilli()));
		hash.put(FIELD_DB_SESSION_ID, dbSessionId == null ? "" : Long.toString(dbSessionId));
		return hash;
	}

	static PlaySessionState fromHash(String sessionId, Map<String, String> hash) {
		String target = hash.getOrDefault(FIELD_TARGET_PAIRS, "");
		String dbId = hash.getOrDefault(FIELD_DB_SESSION_ID, "");
		return new PlaySessionState(
				sessionId,
				Long.parseLong(required(hash, FIELD_USER_ID)),
				Long.parseLong(required(hash, FIELD_STYLE_TAG_ID)),
				PlayMode.valueOf(required(hash, FIELD_MODE)),
				target.isEmpty() ? null : Integer.valueOf(target),
				Integer.parseInt(hash.getOrDefault(FIELD_DONE_PAIRS, "0")),
				Integer.parseInt(hash.getOrDefault(FIELD_ISSUED_PAIRS, "0")),
				PlaySessionStatus.valueOf(required(hash, FIELD_STATUS)),
				Instant.ofEpochMilli(Long.parseLong(required(hash, FIELD_STARTED_AT))),
				dbId.isEmpty() ? null : Long.valueOf(dbId)
		);
	}

	private static String required(Map<String, String> hash, String field) {
		String value = hash.get(field);
		if (value == null || value.isBlank()) {
			throw new IllegalStateException("session hash is missing field " + field);
		}
		return value;
	}
}
