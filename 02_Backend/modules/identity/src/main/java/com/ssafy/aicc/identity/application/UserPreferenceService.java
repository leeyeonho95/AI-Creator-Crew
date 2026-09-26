package com.ssafy.aicc.identity.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.identity.outbox.IdentityOutbox;

/**
 * 계정의 화면 설정(공개 범위·알림)과 프로필 사진 — Identity 소유 {@code users} 의 칸이다(MSA 6단계, 결정 #32).
 * 전에는 app 의 내 정보 어댑터가 이 칸을 SQL 로 바로 읽고 썼다. 이제 같은 프로세스의 app 은 이 서비스를, 떨어진 app 은
 * Identity 내부 API({@code /internal/v1/users/{id}/preferences}, {@code …/profile-image})를 부른다.
 *
 * <p>JPA 엔티티에 매핑하지 않은 칸들이라(V16) 엔티티를 부풀리지 않고 SQL 로 다룬다. 사진은 공개 프로필 필드라 바꾸면
 * {@code identity.profile-changed} 를 같은 트랜잭션에 남긴다.
 */
@Service
public class UserPreferenceService {

	private static final String SELECT = """
			SELECT nickname, handle, profile_image, public_profile, rank_visible, prompt_default, is_mentor,
			       notify_mentoring_request, notify_mentoring_answer,
			       notify_tier_change, notify_weekly_digest
			  FROM users
			 WHERE users.id = :userId
			""";

	/** 컬럼 이름을 문자열로 조립하지 않는다. 이 표에 있는 것만 SET 절에 들어간다. */
	private static final Map<String, String> COLUMNS = Map.ofEntries(
			Map.entry("publicProfile", "public_profile"),
			Map.entry("rankVisible", "rank_visible"),
			Map.entry("promptDefault", "prompt_default"),
			Map.entry("notifyMentoringRequest", "notify_mentoring_request"),
			Map.entry("notifyMentoringAnswer", "notify_mentoring_answer"),
			Map.entry("notifyTierChange", "notify_tier_change"),
			Map.entry("notifyWeeklyDigest", "notify_weekly_digest"));

	private final JdbcClient jdbc;
	private final IdentityOutbox outbox;

	public UserPreferenceService(JdbcClient jdbc, IdentityOutbox outbox) {
		this.jdbc = jdbc;
		this.outbox = outbox;
	}

	@Transactional(readOnly = true)
	public Optional<Preferences> find(long userId) {
		return jdbc.sql(SELECT)
				.param("userId", userId)
				.query((rs, rowNumber) -> new Preferences(
						rs.getString("nickname"),
						rs.getString("handle"),
						rs.getString("profile_image"),
						rs.getBoolean("public_profile"),
						rs.getBoolean("rank_visible"),
						rs.getString("prompt_default"),
						rs.getBoolean("is_mentor"),
						rs.getBoolean("notify_mentoring_request"),
						rs.getBoolean("notify_mentoring_answer"),
						rs.getBoolean("notify_tier_change"),
						rs.getBoolean("notify_weekly_digest")))
				.optional();
	}

	/**
	 * 보낸 칸만 UPDATE 한다. 전체를 덮어쓰면 두 탭에서 각각 다른 항목을 바꿨을 때 나중 저장이 앞의 것을 되돌린다.
	 * {@code updated_at} 을 같이 올린다.
	 */
	@Transactional
	public void update(long userId, PreferencePatch patch) {
		Map<String, Object> values = new LinkedHashMap<>();
		put(values, "publicProfile", patch.publicProfile());
		put(values, "rankVisible", patch.rankVisible());
		put(values, "promptDefault", patch.promptDefault());
		put(values, "notifyMentoringRequest", patch.notifyMentoringRequest());
		put(values, "notifyMentoringAnswer", patch.notifyMentoringAnswer());
		put(values, "notifyTierChange", patch.notifyTierChange());
		put(values, "notifyWeeklyDigest", patch.notifyWeeklyDigest());
		if (values.isEmpty()) {
			return;
		}
		List<String> assignments = new ArrayList<>();
		values.keySet().forEach(key -> assignments.add(COLUMNS.get(key) + " = :" + key));
		assignments.add("updated_at = CURRENT_TIMESTAMP");
		var statement = jdbc.sql("UPDATE users SET " + String.join(", ", assignments) + " WHERE id = :userId");
		for (Map.Entry<String, Object> entry : values.entrySet()) {
			statement = statement.param(entry.getKey(), entry.getValue());
		}
		statement.param("userId", userId).update();
	}

	/**
	 * 사진을 바꾸거나({@code objectKey} 있음) 지운다(null). 실제로 바뀌었을 때만 {@code profile-changed} 를 남긴다. JPA 의
	 * {@code users.version} 은 건드리지 않는다(이벤트 순서는 {@code profile_version}, V34).
	 */
	@Transactional
	public void changeProfileImage(long userId, String objectKey) {
		int updated = objectKey == null
				? jdbc.sql("UPDATE users SET profile_image = NULL, updated_at = CURRENT_TIMESTAMP"
								+ " WHERE id = :userId AND profile_image IS NOT NULL")
						.param("userId", userId)
						.update()
				: jdbc.sql("UPDATE users SET profile_image = :objectKey, updated_at = CURRENT_TIMESTAMP WHERE id = :userId")
						.param("objectKey", objectKey)
						.param("userId", userId)
						.update();
		if (updated == 1) {
			outbox.appendProfileChanged(userId);
		}
	}

	private static void put(Map<String, Object> values, String key, Object value) {
		if (value != null) {
			values.put(key, value);
		}
	}

	/** @param isMentor 수동으로 켠 멘토 표시. 화면의 멘토 칸은 멘토링 자격과 합쳐 app 이 정한다 */
	public record Preferences(
			String nickname,
			String handle,
			String profileImage,
			boolean publicProfile,
			boolean rankVisible,
			String promptDefault,
			boolean isMentor,
			boolean notifyMentoringRequest,
			boolean notifyMentoringAnswer,
			boolean notifyTierChange,
			boolean notifyWeeklyDigest
	) {
	}

	/** null 인 칸은 그대로 둔다 */
	public record PreferencePatch(
			Boolean publicProfile,
			Boolean rankVisible,
			String promptDefault,
			Boolean notifyMentoringRequest,
			Boolean notifyMentoringAnswer,
			Boolean notifyTierChange,
			Boolean notifyWeeklyDigest
	) {
	}
}
