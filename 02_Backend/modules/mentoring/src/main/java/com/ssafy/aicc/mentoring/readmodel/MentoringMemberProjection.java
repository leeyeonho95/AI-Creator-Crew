package com.ssafy.aicc.mentoring.readmodel;

import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.identity.LocalIdentityEventSink;

/**
 * Identity 이벤트를 Mentoring 회원 읽기 모델({@code mentoring.member_profiles}, V53)에 반영한다(6단계 정책 2). 멘토 목록·대화 화면의
 * 이름·handle·사진·멘토 표시·지갑이 Identity 표 대신 이 표를 읽는다. 돈이 오가는 요청 생성은 이 표가 아니라 Identity 정본을 본다
 * ({@code MentoringAccounts}).
 *
 * <p>멱등·버전 규칙은 Evaluation 의 회원 읽기 모델과 같다. 같은 프로세스의 Identity 는 {@link LocalIdentityEventSink} 로, 떨어진
 * identity-service 는 relay → {@code MentoringEventInboxController} 로 온다.
 */
@Component
public class MentoringMemberProjection implements LocalIdentityEventSink {

	static final Set<String> EVENT_TYPES = Set.of("identity.user-created.v1", "identity.profile-changed.v1");
	private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED", "WITHDRAWN");

	private final JdbcClient jdbc;
	private final ObjectMapper objectMapper;

	MentoringMemberProjection(JdbcClient jdbc, ObjectMapper objectMapper) {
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
				INSERT INTO mentoring.member_event_inbox (event_id, event_type) VALUES (:eventId, :eventType)
				ON CONFLICT (event_id) DO NOTHING
				""")
				.param("eventId", eventId)
				.param("eventType", eventType)
				.update();
		if (accepted == 0) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO mentoring.member_profiles AS p (user_id, handle, nickname, profile_image, status, is_mentor,
				                                            wallet_address, version, updated_at)
				VALUES (:userId, :handle, :nickname, :profileImage, :status, :isMentor, :walletAddress, :version,
				        CURRENT_TIMESTAMP)
				ON CONFLICT (user_id) DO UPDATE SET
				    handle = EXCLUDED.handle,
				    nickname = EXCLUDED.nickname,
				    profile_image = EXCLUDED.profile_image,
				    status = EXCLUDED.status,
				    is_mentor = EXCLUDED.is_mentor,
				    wallet_address = EXCLUDED.wallet_address,
				    version = EXCLUDED.version,
				    updated_at = CURRENT_TIMESTAMP
				WHERE p.version < EXCLUDED.version
				""")
				.param("userId", Long.parseLong(snapshot.userId()))
				.param("handle", snapshot.handle())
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

	/** 길이는 V53 열 크기다 */
	public static boolean valid(Snapshot snapshot) {
		return snapshot != null && snapshot.userId() != null && snapshot.userId().matches("^[1-9][0-9]{0,17}$")
				&& snapshot.version() >= 0
				&& snapshot.nickname() != null && !snapshot.nickname().isBlank() && snapshot.nickname().length() <= 50
				&& (snapshot.handle() == null || snapshot.handle().length() <= 20)
				&& (snapshot.profileImageKey() == null || snapshot.profileImageKey().length() <= 1024)
				&& (snapshot.walletAddress() == null || snapshot.walletAddress().length() <= 42)
				&& snapshot.status() != null && STATUSES.contains(snapshot.status());
	}

	/** Identity {@code ProfileSnapshot} JSON 중 Mentoring 이 쓰는 필드 */
	public record Snapshot(String userId, String handle, String nickname, String profileImageKey, String status,
			boolean isMentor, String walletAddress, long version) {
	}
}
