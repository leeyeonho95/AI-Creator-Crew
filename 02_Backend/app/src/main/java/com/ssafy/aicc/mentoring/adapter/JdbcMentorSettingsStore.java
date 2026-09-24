package com.ssafy.aicc.mentoring.adapter;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.profile.ProfileSources;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;

@Component
class JdbcMentorSettingsStore implements MentorSettingsStore {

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
	 * 성적으로 멘토 자격이 되는가 — 한 화풍에 20경기 이상 작품이 3개 이상. 투표·레이팅은 Evaluation 소유라 Evaluation 프로필
	 * 조각의 판정을 쓴다(결정 #37 §5). 창작자 랭킹에 점수가 있는 화풍이 하나라도 있다는 것과 같은 조건이다.
	 */
	@Override
	public boolean qualifiedByRecord(long userId) {
		return profiles.evaluation(userId, 0).qualifiedByRecord();
	}
}
