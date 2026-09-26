package com.ssafy.aicc.artwork.service;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * 투표·랭킹이 쓰는 활성 화풍 목록 — Artwork 소유 표({@code tags})를 다른 도메인에 내주는 창구(MSA 4단계). 같은 app 안의
 * Evaluation 은 이 서비스를, 떨어진 evaluation-service 는 {@code GET /internal/v1/artworks/styles} 를 부른다.
 * {@code /api/styles} 는 작품 수 집계가 목적이라 따로 둔다.
 */
@Service
public class StyleDirectory {

	private final JdbcClient jdbc;

	StyleDirectory(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** {@code category = 'STYLE'}, {@code active = true} 인 태그를 {@code sort_order, id} 순으로 */
	public List<ActiveStyle> activeStyles() {
		return jdbc.sql("""
				SELECT id, code, display_name
				FROM tags
				WHERE category = 'STYLE' AND active = true
				ORDER BY sort_order, id
				""")
				.query((row, index) -> new ActiveStyle(row.getLong("id"), row.getString("code"),
						row.getString("display_name")))
				.list();
	}

	/** @param id {@code tags.id}. API 의 {@code styleId} 가 이 값이다 */
	public record ActiveStyle(long id, String code, String displayName) {
	}
}
