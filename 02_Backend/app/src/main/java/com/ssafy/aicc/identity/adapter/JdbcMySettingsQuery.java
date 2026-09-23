package com.ssafy.aicc.identity.adapter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.identity.outbox.IdentityOutbox;
import com.ssafy.aicc.identity.service.MySettingsQuery;

@Component
class JdbcMySettingsQuery implements MySettingsQuery {

	private static final String SELECT = """
			SELECT nickname, handle, profile_image, public_profile, rank_visible, prompt_default,
			       /* 멘토 칸을 보여줄지. **is_mentor 가 아니다** - 그 칸을 켜주는 코드가
			          없어서 늘 false 였다. 자격은 계산으로 나오고 끄는 것만 저장한다
			          (mentor_settings.opted_out, V35). 규칙은 창작자 랭킹과 같다.
			          is_mentor 는 수동 부여로 남긴다 - 자격이 없어도 켜 둔 경우를 존중한다 */
			       (COALESCE(ms.opted_out, false) = false AND (users.is_mentor = true OR EXISTS (
			          SELECT 1
			            FROM artwork_ratings r
			            JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE'
			            JOIN artwork_tags st ON st.artwork_id = a.id AND st.primary_style = true
			           WHERE a.creator_id = users.id AND r.comparison_count >= 20
			           GROUP BY st.tag_id
			          HAVING count(*) >= 3))) AS is_mentor,
			       ms.price AS mentor_price, ms.daily_limit AS mentor_daily_limit,
			       notify_mentoring_request, notify_mentoring_answer,
			       notify_tier_change, notify_weekly_digest
			  FROM users
			  -- 멘토 설정은 Mentoring 소유 표에 있다(V35). 행이 없으면 기본값이다
			  LEFT JOIN mentor_settings ms ON ms.user_id = users.id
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

	private final JdbcClient jdbcClient;

	private final IdentityOutbox outbox;

	JdbcMySettingsQuery(JdbcClient jdbcClient, IdentityOutbox outbox) {
		this.jdbcClient = jdbcClient;
		this.outbox = outbox;
	}

	@Override
	public Settings find(long userId) {
		return jdbcClient.sql(SELECT)
				.param("userId", userId)
				.query((rs, rowNumber) -> new Settings(
						rs.getString("nickname"),
						rs.getString("handle"),
						rs.getString("profile_image"),
						rs.getBoolean("public_profile"),
						rs.getBoolean("rank_visible"),
						rs.getString("prompt_default"),
						rs.getBoolean("is_mentor"),
						rs.getObject("mentor_price", Integer.class),
						rs.getObject("mentor_daily_limit", Integer.class),
						rs.getBoolean("notify_mentoring_request"),
						rs.getBoolean("notify_mentoring_answer"),
						rs.getBoolean("notify_tier_change"),
						rs.getBoolean("notify_weekly_digest")))
				.optional()
				.orElseThrow(() -> new IllegalStateException("사용자를 찾을 수 없습니다: " + userId));
	}

	/**
	 * 보낸 칸만 UPDATE 한다.
	 *
	 * <p>전체를 덮어쓰면 두 탭에서 각각 다른 항목을 바꿨을 때 나중 저장이 앞의 것을 되돌린다.
	 * 화면도 바뀐 것만 보낸다(`Partial<Settings>`).
	 *
	 * <p>{@code updated_at} 을 같이 올린다. 안 그러면 설정만 바꾼 사용자가 영영 옛날 사람으로 남는다.
	 */
	@Override
	@Transactional
	public void update(long userId, Patch patch) {
		if (patch.isEmpty()) {
			return;
		}
		updateMentorSettings(userId, patch);
		Map<String, Object> values = new LinkedHashMap<>();
		put(values, "publicProfile", patch.publicProfile());
		put(values, "rankVisible", patch.rankVisible());
		put(values, "promptDefault", patch.promptDefault());
		put(values, "notifyMentoringRequest", patch.notifyMentoringRequest());
		put(values, "notifyMentoringAnswer", patch.notifyMentoringAnswer());
		put(values, "notifyTierChange", patch.notifyTierChange());
		put(values, "notifyWeeklyDigest", patch.notifyWeeklyDigest());

		List<String> assignments = new ArrayList<>();
		values.keySet().forEach(key -> assignments.add(COLUMNS.get(key) + " = :" + key));
		assignments.add("updated_at = CURRENT_TIMESTAMP");

		var statement = jdbcClient.sql(
				"UPDATE users SET " + String.join(", ", assignments) + " WHERE id = :userId");
		for (Map.Entry<String, Object> entry : values.entrySet()) {
			statement = statement.param(entry.getKey(), entry.getValue());
		}
		statement.param("userId", userId).update();
	}

	/**
	 * 사진은 공개 프로필 필드다. {@code identity.profile-changed} 를 같은 트랜잭션에 남긴다. JPA 의
	 * {@code users.version} 은 건드리지 않는다(이벤트 순서는 {@code profile_version}, V34) — 다른 서비스의 사용자 읽기 모델이 이 이벤트로 사진을 따라온다
	 * ({@code features/identity/msa-identity-service.md} §6.2).
	 */
	@Override
	@Transactional
	public void setProfileImage(long userId, String objectKey) {
		int updated = jdbcClient.sql("UPDATE users SET profile_image = :objectKey,"
						+ " updated_at = CURRENT_TIMESTAMP WHERE id = :userId")
				.param("objectKey", objectKey)
				.param("userId", userId)
				.update();
		if (updated == 1) {
			outbox.appendProfileChanged(userId);
		}
	}

	@Override
	@Transactional
	public void clearProfileImage(long userId) {
		int updated = jdbcClient.sql("UPDATE users SET profile_image = NULL,"
						+ " updated_at = CURRENT_TIMESTAMP WHERE id = :userId AND profile_image IS NOT NULL")
				.param("userId", userId)
				.update();
		if (updated == 1) {
			outbox.appendProfileChanged(userId);
		}
	}

	/**
	 * 멘토 칸은 Mentoring 소유 표에 쓴다(V35). 보낸 칸만 바꾸는 규칙은 users 쪽과 같다 — 행이 없으면 만든다.
	 */
	private void updateMentorSettings(long userId, Patch patch) {
		if (patch.mentorPrice() == null && patch.mentorDailyLimit() == null && patch.mentorOptedOut() == null) {
			return;
		}
		jdbcClient.sql("""
				INSERT INTO mentor_settings (user_id, price, daily_limit, opted_out)
				VALUES (:userId, :price, :dailyLimit, COALESCE(:optedOut, false))
				ON CONFLICT (user_id) DO UPDATE SET
				    price = COALESCE(:price, mentor_settings.price),
				    daily_limit = COALESCE(:dailyLimit, mentor_settings.daily_limit),
				    opted_out = COALESCE(:optedOut, mentor_settings.opted_out),
				    updated_at = CURRENT_TIMESTAMP
				""")
				.param("userId", userId)
				.param("price", patch.mentorPrice())
				.param("dailyLimit", patch.mentorDailyLimit())
				.param("optedOut", patch.mentorOptedOut())
				.update();
	}

	private static void put(Map<String, Object> values, String key, Object value) {
		if (value != null) {
			values.put(key, value);
		}
	}
}
