package com.ssafy.aicc.evaluation.readmodel;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.evaluation.application.ArtworkStatusLookup;

/**
 * {@link ArtworkStatusLookup}의 `artworks` 구현. 업로드가 끝난 상태만 true다.
 * `hidden`은 보지 않는다 — 숨긴 작품의 Rating도 조회할 수 있어야 한다(api.md 3.1).
 */
@Component
class JdbcArtworkStatusLookup implements ArtworkStatusLookup {

	private static final String SQL = """
			SELECT 1 FROM candidate_artworks
			WHERE artwork_id = :artworkId
			  AND status IN ('ACTIVE', 'WITHDRAWN')
			  AND deleted = false
			""";

	private final JdbcClient jdbcClient;

	JdbcArtworkStatusLookup(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public boolean isUploadCompleted(long artworkId) {
		return jdbcClient.sql(SQL)
				.param("artworkId", artworkId)
				.query(Integer.class)
				.optional()
				.isPresent();
	}
}
