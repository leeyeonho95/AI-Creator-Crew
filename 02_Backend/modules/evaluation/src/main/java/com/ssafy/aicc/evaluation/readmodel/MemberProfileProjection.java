package com.ssafy.aicc.evaluation.readmodel;

import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.identity.LocalIdentityEventSink;

/**
 * Identity 이벤트를 Evaluation 회원 읽기 모델({@code evaluation.member_profiles}, V43)에 반영한다(MSA 4단계).
 * 창작자 표시(이름·사진·멘토)와 보상 지급 판단(상태·지갑)이 Identity 표 대신 이 표를 읽는다.
 *
 * <p>멱등·버전 규칙은 app 의 사용자 읽기 모델과 같다. 같은 프로세스의 Identity 는 {@link LocalIdentityEventSink} 로,
 * 떨어진 identity-service 는 relay → {@code MemberEventInboxController} 로 온다.
 */
@Component
public class MemberProfileProjection implements LocalIdentityEventSink {

	static final Set<String> EVENT_TYPES = Set.of("identity.user-created.v1", "identity.profile-changed.v1");
	private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED", "WITHDRAWN");

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;

	MemberProfileProjection(JdbcClient jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	@Override
	public boolean accept(String eventId, String eventType, String payload) {
		Snapshot snapshot = parse(payload);
		if (!EVENT_TYPES.contains(eventType) || !valid(snapshot)) {
			return false;
		}
		apply(eventId, eventType, snapshot);
		return true;
	}

	@Transactional
	public boolean apply(String eventId, String eventType, Snapshot snapshot) {
		int accepted = jdbc.sql("""
				INSERT INTO member_event_inbox (event_id, event_type) VALUES (:eventId, :eventType)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", eventId)
				.param("eventType", eventType)
				.update();
		if (accepted == 0) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO member_profiles (user_id, nickname, profile_image, status, is_mentor, wallet_address, version,
				                             updated_at)
				VALUES (:userId, :nickname, :profileImage, :status, :isMentor, :walletAddress, :version, CURRENT_TIMESTAMP)
				ON CONFLICT (user_id) DO UPDATE SET
				    nickname = EXCLUDED.nickname,
				    profile_image = EXCLUDED.profile_image,
				    status = EXCLUDED.status,
				    is_mentor = EXCLUDED.is_mentor,
				    wallet_address = EXCLUDED.wallet_address,
				    version = EXCLUDED.version,
				    updated_at = CURRENT_TIMESTAMP
				WHERE member_profiles.version < EXCLUDED.version
				""")
				.param("userId", Long.parseLong(snapshot.userId()))
				.param("nickname", snapshot.nickname())
				.param("profileImage", snapshot.profileImageKey())
				.param("status", snapshot.status())
				.param("isMentor", snapshot.isMentor())
				.param("walletAddress", snapshot.walletAddress())
				.param("version", snapshot.version())
				.update() == 1;
	}

	public Snapshot parse(String payload) {
		try {
			return objectMapper.readValue(payload, Snapshot.class);
		} catch (JacksonException | IllegalArgumentException broken) {
			return null;
		}
	}

	/** 길이는 V43 열 크기다 */
	public static boolean valid(Snapshot snapshot) {
		return snapshot != null && snapshot.userId() != null && snapshot.userId().matches("^[1-9][0-9]{0,17}$")
				&& snapshot.version() >= 0
				&& snapshot.nickname() != null && !snapshot.nickname().isBlank() && snapshot.nickname().length() <= 50
				&& (snapshot.profileImageKey() == null || snapshot.profileImageKey().length() <= 1024)
				&& (snapshot.walletAddress() == null || snapshot.walletAddress().length() <= 42)
				&& snapshot.status() != null && STATUSES.contains(snapshot.status());
	}

	/** Identity {@code ProfileSnapshot} JSON 중 Evaluation 이 쓰는 필드 */
	public record Snapshot(String userId, String nickname, String profileImageKey, String status, boolean isMentor,
			String walletAddress, long version) {
	}
}
