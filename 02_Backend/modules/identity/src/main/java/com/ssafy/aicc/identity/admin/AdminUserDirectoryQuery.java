package com.ssafy.aicc.identity.admin;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.composition.AdminFragments.AdminUser;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUserPage;

/**
 * 관리자 회원 목록의 바탕(결정 #37 §3.1). 계정과 제재 단계가 Identity 소유라(결정 #35) 여기서 한 번에 센다. 작품·투표 통계는
 * 조립하는 쪽이 Artwork·Evaluation 에 따로 묻는다. 내부 API 와 같은 프로세스 조립(app 단독)이 같이 쓴다.
 */
@Component
public class AdminUserDirectoryQuery {

	/** handle 이 비어 있는 옛 행도 화면이 비지 않게 한다. 제재 경로도 이 값으로 다시 찾는다 */
	private static final String HANDLE = "COALESCE(account.handle, 'u' || account.id)";

	/**
	 * 화면에 보이는 상태. 계정이 정지되면 어뷰징 판정이 무엇이든 정지가 사실이므로 그것이 이긴다. 그 외에는 제재 단계를 쓰고,
	 * 기록이 없으면 정상이다. 별칭을 {@code WHERE} 에서 못 쓰므로 필터도 이 식을 그대로 다시 쓴다.
	 */
	private static final String STATUS = """
			CASE WHEN account.status = 'SUSPENDED' THEN 'SUSPENDED' ELSE COALESCE(sanction.status, 'NORMAL') END""";

	private static final String SELECT = "SELECT account.id, " + HANDLE + " AS handle, account.nickname,"
			+ " account.created_at, " + STATUS + " AS status, sanction.note\n";

	private static final String FROM = """
			FROM users account
			LEFT JOIN user_sanctions sanction ON sanction.user_id = account.id
			""";

	private static final RowMapper<AdminUser> MAPPER = (rs, row) -> new AdminUser(rs.getLong("id"),
			rs.getString("handle"), rs.getString("nickname"), rs.getObject("created_at", OffsetDateTime.class),
			rs.getString("status"), rs.getString("note"));

	private final JdbcClient jdbc;

	AdminUserDirectoryQuery(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * @param status 화면 상태로 거른다. null 이면 전부다
	 */
	public AdminUserPage find(String keyword, String status, int limit) {
		Map<String, Object> params = new HashMap<>();
		String where = where(keyword, status, params);
		List<AdminUser> items = jdbc.sql(SELECT + FROM + where
						+ "ORDER BY account.created_at DESC, account.id DESC\nLIMIT :limit\n")
				.params(params).param("limit", limit).query(MAPPER).list();
		long total = jdbc.sql("SELECT count(*)\n" + FROM + where).params(params).query(Long.class).single();
		return new AdminUserPage(items, total);
	}

	/** 제재가 걸린 사람들. 방금 처리한 것이 위에 오도록 최근 판정 순이다 */
	public AdminUserPage sanctioned(int limit) {
		String where = "WHERE sanction.status IS NOT NULL AND sanction.status <> 'NORMAL'\n";
		List<AdminUser> items = jdbc.sql(SELECT + FROM + where
						+ "ORDER BY sanction.decided_at DESC, account.id DESC\nLIMIT :limit\n")
				.param("limit", limit).query(MAPPER).list();
		long total = jdbc.sql("SELECT count(*)\n" + FROM + where).query(Long.class).single();
		return new AdminUserPage(items, total);
	}

	public Optional<AdminUser> findOne(long userId) {
		return jdbc.sql(SELECT + FROM + "WHERE account.id = :userId\n").param("userId", userId).query(MAPPER).optional();
	}

	private static String where(String keyword, String status, Map<String, Object> params) {
		StringBuilder sql = new StringBuilder("WHERE true\n");
		if (keyword != null && !keyword.isBlank()) {
			sql.append("AND (").append(HANDLE).append(" ILIKE :keyword OR account.nickname ILIKE :keyword)\n");
			params.put("keyword", "%" + keyword.trim() + "%");
		}
		if (status != null) {
			sql.append("AND ").append(STATUS).append(" = :status\n");
			params.put("status", status);
		}
		return sql.toString();
	}
}
