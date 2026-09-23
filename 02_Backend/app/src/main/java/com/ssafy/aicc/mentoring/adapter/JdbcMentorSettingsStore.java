package com.ssafy.aicc.mentoring.adapter;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.mentoring.service.MentorSettingsStore;

@Component
class JdbcMentorSettingsStore implements MentorSettingsStore {

	/** 자격 규칙. {@code JdbcMentorQuery} 와 같은 상수다 */
	private static final int MIN_MATCHES = RatingDisclosure.RANK_ELIGIBLE_FROM;
	private static final int TOP_WORKS = 3;

	private final JdbcClient jdbc;

	JdbcMentorSettingsStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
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

	@Override
	public boolean qualifiedByRecord(long userId) {
		return Boolean.TRUE.equals(jdbc.sql("""
				SELECT EXISTS (
				    SELECT 1
				      FROM artwork_ratings r
				      JOIN artworks a ON a.id = r.artwork_id AND a.status = 'ACTIVE'
				      JOIN artwork_tags s ON s.artwork_id = a.id AND s.primary_style = true
				     WHERE a.creator_id = :userId AND r.comparison_count >= :minMatches
				     GROUP BY s.tag_id
				    HAVING count(*) >= :topWorks)
				""")
				.param("userId", userId)
				.param("minMatches", MIN_MATCHES)
				.param("topWorks", TOP_WORKS)
				.query(Boolean.class)
				.single());
	}
}
