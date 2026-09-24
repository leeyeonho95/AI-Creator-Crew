package com.ssafy.aicc.mentoring.adapter;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.profile.ProfileSources;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;

@Component
class JdbcMentorSettingsStore implements MentorSettingsStore {

	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(JdbcMentorSettingsStore.class);

	private final JdbcClient jdbc;
	private final ProfileSources profiles;

	JdbcMentorSettingsStore(JdbcClient jdbc, ProfileSources profiles) {
		this.jdbc = jdbc;
		this.profiles = profiles;
	}

	@Override
	public Settings find(long userId) {
		return jdbc.sql("SELECT price, daily_limit, opted_out FROM mentor_settings WHERE user_id = :userId")
				.param("userId", userId)
				.query((row, index) -> new Settings(
						row.getObject("price", Integer.class),
						row.getObject("daily_limit", Integer.class),
						row.getBoolean("opted_out")))
				.optional()
				.orElse(Settings.DEFAULT);
	}

	/** 행이 없으면 만든다. 두 탭에서 각각 다른 칸을 바꿔도 서로 되돌리지 않는다(COALESCE) */
	@Override
	public void update(long userId, Integer price, Integer dailyLimit, Boolean optedOut) {
		if (price == null && dailyLimit == null && optedOut == null) {
			return;
		}
		jdbc.sql("""
				INSERT INTO mentor_settings (user_id, price, daily_limit, opted_out)
				VALUES (:userId, :price, :dailyLimit, COALESCE(:optedOut, false))
				ON CONFLICT (user_id) DO UPDATE SET
				    price = COALESCE(:price, mentor_settings.price),
				    daily_limit = COALESCE(:dailyLimit, mentor_settings.daily_limit),
				    opted_out = COALESCE(:optedOut, mentor_settings.opted_out),
				    updated_at = CURRENT_TIMESTAMP
				""")
				.param("userId", userId)
				.param("price", price)
				.param("dailyLimit", dailyLimit)
				.param("optedOut", optedOut)
				.update();
	}

	/**
	 * 성적으로 멘토 자격이 되는가 — 한 화풍에 20경기 이상 작품이 3개 이상. 투표·레이팅은 Evaluation 소유라 Evaluation 의 가벼운
	 * 판정 조각을 쓴다(결정 #37 §5). <b>Evaluation 이 응답하지 않으면 자격 없음으로 본다</b> — 내 설정 화면(계정 칸)이 Evaluation
	 * 장애로 통째로 막히지 않게 한다. 그동안 수동 멘토가 아닌 사람에게는 멘토 칸이 잠깐 보이지 않는다.
	 */
	@Override
	public boolean qualifiedByRecord(long userId) {
		try {
			return profiles.qualifiedByRecord(userId);
		} catch (RuntimeException unavailable) {
			log.warn("멘토 자격을 확인하지 못해 자격 없음으로 본다 userId={} error={}", userId, unavailable.toString());
			return false;
		}
	}
}
