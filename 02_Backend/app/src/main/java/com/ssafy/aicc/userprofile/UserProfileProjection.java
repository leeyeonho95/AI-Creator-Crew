package com.ssafy.aicc.userprofile;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.identity.LocalIdentityEventSink;

/**
 * Identity 이벤트를 {@code user_profiles} 읽기 모델에 반영한다(V33).
 *
 * <p><b>멱등이다.</b> 같은 {@code eventId} 는 {@code identity_event_inbox} 가 한 번만 들인다. 순서가 뒤바뀌어
 * 와도 {@code version} 이 낮은 스냅샷은 버린다 — 그래서 relay 가 timeout 뒤 다시 보내도, 두 이벤트가 엇갈려
 * 와도 결과가 같다.
 *
 * <p>두 길로 받는다. identity-service 가 따로 돌면 HTTP 수신부({@code IdentityEventInboxController})로,
 * Identity 가 같은 app 안에서 돌면 {@link LocalIdentityEventSink} 로 기록 트랜잭션 안에서 바로 받는다.
 */
@Component
class UserProfileProjection implements LocalIdentityEventSink {

	static final Set<String> EVENT_TYPES = Set.of("identity.user-created.v1", "identity.profile-changed.v1");
	private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED", "WITHDRAWN");

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;

	UserProfileProjection(JdbcClient jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	/** 같은 app 안의 Identity 가 부른다. 부른 쪽 트랜잭션에 들어간다 */
	@Override
	public boolean accept(String eventId, String eventType, String payload) {
		ProfileSnapshot snapshot;
		try {
			snapshot = objectMapper.readValue(payload, ProfileSnapshot.class);
		} catch (JacksonException e) {
			return false;
		}
		if (!EVENT_TYPES.contains(eventType) || !valid(snapshot)) {
			return false;
		}
		apply(eventId, eventType, snapshot);
		return true;
	}

	/** @return 이번 이벤트로 읽기 모델이 바뀌었으면 true. 이미 받았거나 더 새 버전이 있어 버렸으면 false */
	@Transactional
	boolean apply(String eventId, String eventType, ProfileSnapshot snapshot) {
		int accepted = jdbc.sql("""
				INSERT INTO identity_event_inbox (event_id, event_type) VALUES (:eventId, :eventType)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", eventId)
				.param("eventType", eventType)
				.update();
		if (accepted == 0) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO user_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address,
				                           version, created_at, updated_at)
				VALUES (:userId, :nickname, :handle, :profileImage, :status, :isMentor, :walletAddress, :version,
				        :createdAt, CURRENT_TIMESTAMP)
				ON CONFLICT (user_id) DO UPDATE SET
				    nickname = EXCLUDED.nickname,
				    handle = EXCLUDED.handle,
				    profile_image = EXCLUDED.profile_image,
				    status = EXCLUDED.status,
				    is_mentor = EXCLUDED.is_mentor,
				    wallet_address = EXCLUDED.wallet_address,
				    version = EXCLUDED.version,
				    created_at = COALESCE(user_profiles.created_at, EXCLUDED.created_at),
				    updated_at = CURRENT_TIMESTAMP
				WHERE user_profiles.version < EXCLUDED.version
				""")
				.param("userId", Long.parseLong(snapshot.userId()))
				.param("nickname", snapshot.nickname())
				.param("handle", snapshot.handle())
				.param("profileImage", snapshot.profileImageKey())
				.param("status", snapshot.status())
				.param("isMentor", snapshot.isMentor())
				.param("walletAddress", snapshot.walletAddress())
				.param("version", snapshot.version())
				.param("createdAt", snapshot.createdAt() == null ? null
						: OffsetDateTime.ofInstant(snapshot.createdAt(), ZoneOffset.UTC))
				.update() == 1;
	}

	/**
	 * 받은 스냅샷이 계약을 지키는가. 어기면 다시 보내도 같으므로 400 으로 돌려보낸다. 길이는 V33 열 크기다 —
	 * 넘치면 DB 오류(500)가 나서 보내는 쪽이 영구 오류를 끝없이 재시도한다.
	 */
	static boolean valid(ProfileSnapshot snapshot) {
		return snapshot != null && snapshot.userId() != null && snapshot.userId().matches("^[1-9][0-9]{0,17}$")
				&& snapshot.version() >= 0
				&& snapshot.nickname() != null && !snapshot.nickname().isBlank() && snapshot.nickname().length() <= 50
				&& fits(snapshot.handle(), 20)
				&& fits(snapshot.profileImageKey(), 1024)
				&& fits(snapshot.walletAddress(), 42)
				&& snapshot.status() != null && STATUSES.contains(snapshot.status());
	}

	private static boolean fits(String value, int max) {
		return value == null || value.length() <= max;
	}

	/** Identity {@code IdentityOutbox.ProfileSnapshot} 과 같은 JSON 계약. 공통 record 는 두지 않는다(§6.3 B2) */
	record ProfileSnapshot(String userId, String nickname, String handle, String profileImageKey, String status,
			boolean isMentor, String walletAddress, long version, Instant createdAt) {
	}
}
