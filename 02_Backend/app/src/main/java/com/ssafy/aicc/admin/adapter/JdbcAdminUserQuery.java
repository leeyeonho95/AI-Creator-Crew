package com.ssafy.aicc.admin.adapter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.domain.UserSanctionStatus;
import com.ssafy.aicc.admin.service.AdminUserQuery;

@Component
class JdbcAdminUserQuery implements AdminUserQuery {

	/** handle 은 V17 이 백필했지만 null 인 행이 남아 있어도 화면이 비지 않게 한다. */
	private static final String HANDLE = "COALESCE(account.handle, 'u' || account.user_id)";

	/**
	 * 화면에 보이는 상태.
	 *
	 * <p>두 축을 여기서 하나로 합친다. 계정이 정지되면({@code users.status}) 어뷰징 판정이
	 * 무엇이든 정지가 사실이므로 그것이 이긴다. 그 외에는 어뷰징 판정을 쓰고, 판정 이력이
	 * 없으면 정상이다.
	 *
	 * <p>별칭을 {@code WHERE} 에서 못 쓰므로 필터도 이 식을 그대로 다시 쓴다.
	 */
	private static final String STATUS = """
			CASE
				WHEN account.status = 'SUSPENDED' THEN 'SUSPENDED'
				ELSE COALESCE(sanction.status, 'NORMAL')
			END
			""";

	private static final String SELECT = """
			SELECT %s AS handle,
				account.nickname,
				account.created_at,
				(SELECT count(*)
					FROM artworks work
					WHERE work.creator_id = account.user_id
					AND work.status NOT IN ('UPLOAD_PENDING', 'UPLOAD_EXPIRED')) AS works,
				vote_stats.total_votes,
				vote_stats.gold_total,
				vote_stats.gold_passed,
				vote_stats.avg_response_ms,
				%s AS status,
				sanction.note
			""".formatted(HANDLE, STATUS);

	/**
	 * 골드 스탠다드 통과 판정.
	 *
	 * <p><b>근사치다.</b> 골드 쌍은 레이팅 차 400 이상으로 뽑지만 「그때 어느 쪽이 높았는지」를
	 * {@code votes} 에 남기지 않는다. 그래서 <b>현재</b> 레이팅으로 비교한다. 400 차이가 뒤집히는
	 * 일은 드물지만 0 은 아니다 - 정확히 하려면 {@code votes} 에 기대 승자를 적어야 하고
	 * 그건 투표 파트 코드를 건드리는 일이라 여기서 하지 않는다.
	 *
	 * <p>레이팅 행이 없는 작품이 섞인 쌍은 <b>분모에서도 뺀다.</b> {@code NULL >= x} 가 거짓이
	 * 되어 조용히 「B 가 정답」으로 흘러가면, 판정이 없는 것이 오답으로 기록된다.
	 */
	private static final String FROM = """
			FROM user_profiles account
			LEFT JOIN user_sanctions sanction ON sanction.user_id = account.user_id
			LEFT JOIN LATERAL (
				SELECT count(*) AS total_votes,
					count(*) FILTER (WHERE vote.gold_standard
						AND vote.result = 'SELECTED'
						AND rating_a.rating_milli IS NOT NULL
						AND rating_b.rating_milli IS NOT NULL) AS gold_total,
					count(*) FILTER (WHERE vote.gold_standard
						AND vote.result = 'SELECTED'
						AND rating_a.rating_milli IS NOT NULL
						AND rating_b.rating_milli IS NOT NULL
						AND vote.selected_artwork_id = CASE
							WHEN rating_a.rating_milli >= rating_b.rating_milli
								THEN vote.artwork_a_id
							ELSE vote.artwork_b_id
						END) AS gold_passed,
					avg(vote.response_time_ms) FILTER (WHERE vote.result = 'SELECTED')
						AS avg_response_ms
				FROM votes vote
				LEFT JOIN artwork_ratings rating_a ON rating_a.artwork_id = vote.artwork_a_id
				LEFT JOIN artwork_ratings rating_b ON rating_b.artwork_id = vote.artwork_b_id
				WHERE vote.voter_id = account.user_id
			) vote_stats ON true
			""";

	private static final RowMapper<Row> MAPPER = (rs, rowNum) -> new Row(
			rs.getString("handle"),
			rs.getString("nickname"),
			rs.getObject("created_at", OffsetDateTime.class),
			rs.getLong("works"),
			rs.getLong("total_votes"),
			passRate(rs.getLong("gold_total"), rs.getLong("gold_passed")),
			seconds(rs.getBigDecimal("avg_response_ms")),
			UserSanctionStatus.valueOf(rs.getString("status")),
			rs.getString("note"));

	private final JdbcClient jdbcClient;

	JdbcAdminUserQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Row> find(String keyword, Filter filter, int limit) {
		Map<String, Object> params = new HashMap<>();
		params.put("limit", limit);
		String sql = SELECT + FROM + where(keyword, filter, params) + """
				ORDER BY account.created_at DESC, account.user_id DESC
				LIMIT :limit
				""";
		return jdbcClient.sql(sql).params(params).query(MAPPER).list();
	}

	/**
	 * 제재가 걸린 사람들. 상태가 붙은 순서가 아니라 최근 판정 순으로 준다 - 방금 처리한 것이
	 * 위에 와야 대시보드에서 무엇이 바뀌었는지 보인다.
	 */
	@Override
	public List<Row> findSanctioned(int limit) {
		String sql = SELECT + FROM + """
				WHERE true
				AND sanction.status IS NOT NULL
				AND sanction.status <> 'NORMAL'
				ORDER BY sanction.decided_at DESC, account.user_id DESC
				LIMIT :limit
				""";
		return jdbcClient.sql(sql).param("limit", limit).query(MAPPER).list();
	}

	/**
	 * 한 명. 방금 제재한 유저를 돌려줄 때 쓴다.
	 *
	 * <p>목록에서 골라내지 않는 이유는 검색어·필터 조건 밖으로 밀려날 수 있어서다 -
	 * 「검토 대상」을 보고 있다가 정상으로 풀면 그 줄이 목록에서 사라진다
	 * ({@code ReviewQueueQuery.findOne} 과 같은 판단이다).
	 */
	@Override
	public Optional<Row> findOne(long userId) {
		return jdbcClient.sql(SELECT + FROM + "WHERE account.user_id = :userId\n")
				.param("userId", userId)
				.query(MAPPER)
				.optional();
	}

	/**
	 * handle 로 사용자를 찾는다. 대소문자를 무시한다 - {@code uk_users_handle} 이
	 * {@code lower(handle)} 로 걸려 있고 프론트 중복 확인도 소문자로 비교한다.
	 *
	 * <p>{@code COALESCE} 를 거는 이유는 목록이 내려보낸 handle 을 그대로 다시 받기 때문이다.
	 * 컬럼이 비어 {@code u12} 로 보여 준 사람을 {@code u12} 로 제재할 수 있어야 한다.
	 */
	@Override
	public Optional<Long> findUserIdByHandle(String handle) {
		if (handle == null || handle.isBlank()) {
			return Optional.empty();
		}
		String sql = """
				SELECT account.user_id
				FROM user_profiles account
				WHERE lower(%s) = lower(:handle)
				""".formatted(HANDLE);
		return jdbcClient.sql(sql).param("handle", handle.trim()).query(Long.class).optional();
	}

	/**
	 * 건수는 투표 집계를 빼고 센다. 상태와 검색어만 보면 되는데 {@code votes} 를 훑을 이유가 없다.
	 */
	@Override
	public long count(String keyword, Filter filter) {
		Map<String, Object> params = new HashMap<>();
		String sql = """
				SELECT count(*)
				FROM user_profiles account
				LEFT JOIN user_sanctions sanction ON sanction.user_id = account.user_id
				%s
				""".formatted(where(keyword, filter, params));
		return jdbcClient.sql(sql).params(params).query(Long.class).single();
	}

	/**
	 * {@code WHERE} 절과 파라미터를 함께 만든다.
	 *
	 * <p>바인딩하지 않은 이름을 SQL 에 남기거나 쓰지 않는 이름을 바인딩하면 둘 다 터진다.
	 * 그래서 한 곳에서 같이 만든다.
	 */
	private static String where(String keyword, Filter filter, Map<String, Object> params) {
		StringBuilder sql = new StringBuilder("WHERE true\n");

		if (keyword != null && !keyword.isBlank()) {
			sql.append("AND (").append(HANDLE).append(" ILIKE :keyword")
					.append(" OR account.nickname ILIKE :keyword)\n");
			params.put("keyword", "%" + keyword.trim() + "%");
		}
		String status = statusOf(filter);
		if (status != null) {
			sql.append("AND ").append(STATUS.strip()).append(" = :status\n");
			params.put("status", status);
		}
		return sql.toString();
	}

	private static String statusOf(Filter filter) {
		return switch (filter) {
			case ALL -> null;
			case REVIEW -> "REVIEW";
			case BLOCKED -> "REWARD_BLOCKED";
			case SUSPENDED -> "SUSPENDED";
		};
	}

	/** 골드 쌍을 만난 적이 없으면 null 이다. 0 은 「전부 틀렸다」는 뜻이라 쓸 수 없다. */
	private static Double passRate(long total, long passed) {
		return total == 0 ? null : BigDecimal.valueOf(passed)
				.divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
				.doubleValue();
	}

	private static Double seconds(BigDecimal millis) {
		return millis == null ? null
				: millis.divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP).doubleValue();
	}
}
