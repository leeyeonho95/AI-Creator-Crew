package com.ssafy.aicc.evaluation.adapter;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.StyleCatalog;

/**
 * {@link StyleCatalog}의 `tags` 구현. artwork 모듈의 `/api/styles`와 같은 행을 보지만,
 * 그쪽은 작품 수 집계가 목적이라 쿼리를 공유하지 않는다.
 */
@Component
class JdbcStyleCatalog implements StyleCatalog {

	private static final String ACTIVE_STYLES = """
			SELECT id, code, display_name
			FROM tags
			WHERE category = 'STYLE' AND active = true
			ORDER BY sort_order, id
			""";

	private final JdbcClient jdbcClient;

	JdbcStyleCatalog(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Style> activeStyles() {
		return jdbcClient.sql(ACTIVE_STYLES)
				.query((rs, rowNum) -> new Style(rs.getLong("id"), rs.getString("code"), rs.getString("display_name")))
				.list();
	}

	@Override
	public boolean isActiveStyle(long styleTagId) {
		return jdbcClient.sql("SELECT 1 FROM tags WHERE id = :id AND category = 'STYLE' AND active = true")
				.param("id", styleTagId)
				.query(Integer.class)
				.optional()
				.isPresent();
	}
}
