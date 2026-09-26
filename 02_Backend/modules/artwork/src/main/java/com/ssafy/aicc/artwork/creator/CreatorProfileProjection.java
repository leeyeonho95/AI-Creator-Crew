package com.ssafy.aicc.artwork.creator;

import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.identity.LocalIdentityEventSink;

/**
 * Identity 이벤트를 Artwork 의 창작자 읽기 모델({@code artwork.creator_profiles}, V38)에 반영한다. 갤러리·작품
 * 상세가 창작자 이름·사진·멘토 표시를 여기서 읽는다 — Artwork 는 다른 서비스의 표를 읽지 않는다(상위 설계 §9 단계 3).
 *
 * <p><b>멱등이다.</b> 같은 {@code eventId} 는 {@code creator_event_inbox} 가 한 번만 들이고, {@code version} 이
 * 낮은 스냅샷은 버린다. 두 길로 받는다 — 같은 프로세스의 Identity 는 {@link LocalIdentityEventSink} 로 기록
 * 트랜잭션 안에서, 떨어진 identity-service 는 relay → {@code CreatorEventInboxController}.
 *
 * <p>payload 는 Identity {@code ProfileSnapshot} JSON 이다. 공유 record 를 두지 않고 필요한 필드만 읽는다(§6.3 B2).
 */
@Component
public class CreatorProfileProjection implements LocalIdentityEventSink {

	static final Set<String> EVENT_TYPES = Set.of("identity.user-created.v1", "identity.profile-changed.v1");
	private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED", "WITHDRAWN");

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;

	CreatorProfileProjection(JdbcClient jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	/** 같은 app 안의 Identity 가 부른다. 부른 쪽 트랜잭션에 들어간다 */
	@Override
	public boolean accept(String eventId, String eventType, String payload) {
		Snapshot snapshot = parse(payload);
		if (!EVENT_TYPES.contains(eventType) || !valid(snapshot)) {
			return false;
		}
		apply(eventId, eventType, snapshot);
		return true;
	}

	/** @return 이번 이벤트로 읽기 모델이 바뀌었으면 true. 이미 받았거나 더 새 버전이 있어 버렸으면 false */
	@Transactional
	public boolean apply(String eventId, String eventType, Snapshot snapshot) {
		int accepted = jdbc.sql("""
				INSERT INTO creator_event_inbox (event_id, event_type) VALUES (:eventId, :eventType)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", eventId)
				.param("eventType", eventType)
				.update();
		if (accepted == 0) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO creator_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address,
				                              version, updated_at)
				VALUES (:userId, :nickname, :handle, :profileImage, :status, :isMentor, :walletAddress, :version,
				        CURRENT_TIMESTAMP)
				ON CONFLICT (user_id) DO UPDATE SET
				    nickname = EXCLUDED.nickname,
				    handle = EXCLUDED.handle,
				    wallet_address = EXCLUDED.wallet_address,
				    profile_image = EXCLUDED.profile_image,
				    status = EXCLUDED.status,
				    is_mentor = EXCLUDED.is_mentor,
				    version = EXCLUDED.version,
				    updated_at = CURRENT_TIMESTAMP
				WHERE creator_profiles.version < EXCLUDED.version
				""")
				.param("userId", Long.parseLong(snapshot.userId()))
				.param("nickname", snapshot.nickname())
				.param("handle", snapshot.handle())
				.param("walletAddress", snapshot.walletAddress())
				.param("profileImage", snapshot.profileImageKey())
				.param("status", snapshot.status())
				.param("isMentor", snapshot.isMentor())
				.param("version", snapshot.version())
				.update() == 1;
	}

	/** 깨진 JSON 이면 null */
	public Snapshot parse(String payload) {
		try {
			return objectMapper.readValue(payload, Snapshot.class);
		} catch (JacksonException | IllegalArgumentException e) {
			return null;
		}
	}

	/** 받은 스냅샷이 계약을 지키는가. 길이는 V38 열 크기다 — 넘치면 DB 오류가 나서 보내는 쪽이 끝없이 다시 보낸다 */
	public static boolean valid(Snapshot snapshot) {
		return snapshot != null && snapshot.userId() != null && snapshot.userId().matches("^[1-9][0-9]{0,17}$")
				&& snapshot.version() >= 0
				&& snapshot.nickname() != null && !snapshot.nickname().isBlank() && snapshot.nickname().length() <= 50
				&& (snapshot.profileImageKey() == null || snapshot.profileImageKey().length() <= 1024)
				&& (snapshot.handle() == null || snapshot.handle().length() <= 20)
				&& (snapshot.walletAddress() == null || snapshot.walletAddress().length() <= 42)
				&& snapshot.status() != null && STATUSES.contains(snapshot.status());
	}

	/**
	 * Identity {@code ProfileSnapshot} JSON 중 Artwork 가 쓰는 필드. handle 은 관리자 검수 목록(V48), 지갑은 프롬프트 구매 확인(V50)이
	 * 쓴다
	 */
	public record Snapshot(String userId, String nickname, String handle, String profileImageKey, String status,
			boolean isMentor, String walletAddress, long version) {
	}
}
