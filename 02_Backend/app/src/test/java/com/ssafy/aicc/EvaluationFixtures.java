package com.ssafy.aicc;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 평가 테스트가 쓰는 DB 픽스처. gallery 스키마(V2~V5)의 NOT NULL·CHECK 제약을 만족하는 행을 넣는다.
 * 닉네임은 V1_1의 2~12자 제약 때문에 짧게 준다.
 */
final class EvaluationFixtures {

	private EvaluationFixtures() {
	}

	static long insertUser(JdbcClient jdbc, String nickname) {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", nickname)
				.query(Long.class)
				.single();
	}

	static long styleTagId(JdbcClient jdbc, String code) {
		return jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND code = :code")
				.param("code", code)
				.query(Long.class)
				.single();
	}

	/** ACTIVE·비숨김 작품과 대표 스타일 태그를 넣고 작품 ID를 돌려준다. */
	static long insertActiveArtwork(JdbcClient jdbc, long creatorId, long styleTagId) {
		return insertArtwork(jdbc, creatorId, styleTagId, "ACTIVE", false);
	}

	/**
	 * 픽스처 작품 하나.
	 *
	 * <p>{@code origin}은 {@code UPLOADED}로 둔다. V15가 이 컬럼을 NOT NULL로 추가하면서 기본값을
	 * 주지 않으므로 반드시 채워야 한다. 픽스처는 스튜디오 생성물이 아니라 올린 작품에 해당한다 —
	 * {@code studio_generate_jobs}에 대응하는 행이 없으므로 마이그레이션의 백필 규칙과도 같다.
	 */
	static long insertArtwork(JdbcClient jdbc, long creatorId, long styleTagId, String status, boolean hidden) {
		String unique = UUID.randomUUID().toString().replace("-", "");
		boolean uploaded = status.equals("ACTIVE") || status.equals("WITHDRAWN");
		long artworkId = jdbc.sql("""
				INSERT INTO artworks (creator_id, title, status, hidden, hidden_at, image_object_key,
				                      image_content_type, image_size_bytes, image_width, image_height, image_sha256_hash,
				                      upload_expires_at, upload_completed_at, origin)
				VALUES (:creatorId, :title, :status, :hidden,
				        CASE WHEN :hidden THEN CURRENT_TIMESTAMP ELSE NULL END,
				        :objectKey,
				        CASE WHEN :uploaded THEN 'image/png' ELSE NULL END,
				        CASE WHEN :uploaded THEN 2048 ELSE NULL END,
				        CASE WHEN :uploaded THEN 1024 ELSE NULL END,
				        CASE WHEN :uploaded THEN 1024 ELSE NULL END,
				        CASE WHEN :uploaded THEN :sha ELSE NULL END,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes',
				        CASE WHEN :uploaded THEN CURRENT_TIMESTAMP ELSE NULL END,
				        'UPLOADED')
				RETURNING id
				""")
				.param("creatorId", creatorId)
				.param("title", "fixture " + unique.substring(0, 8))
				.param("status", status)
				.param("hidden", hidden)
				.param("objectKey", "works/fixture/" + unique + ".png")
				.param("uploaded", uploaded)
				.param("sha", unique + unique)
				.query(Long.class)
				.single();
		jdbc.sql("""
				INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
				VALUES (:artworkId, :tagId, true, 'USER')
				""")
				.param("artworkId", artworkId)
				.param("tagId", styleTagId)
				.update();
		return artworkId;
	}

	static void insertRating(JdbcClient jdbc, long artworkId, long ratingMilli, long wins, long losses) {
		jdbc.sql("""
				INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count, algorithm_version)
				VALUES (:artworkId, :rating, :wins, :losses, :count, 'elo-int-v1')
				""")
				.param("artworkId", artworkId)
				.param("rating", ratingMilli)
				.param("wins", wins)
				.param("losses", losses)
				.param("count", wins + losses)
				.update();
	}

	static long insertPlaySession(JdbcClient jdbc, long userId, long styleTagId) {
		return jdbc.sql("""
				INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode, target_pairs, started_at)
				VALUES (:key, :userId, :styleTagId, 'RECOMMENDED', 10, CURRENT_TIMESTAMP)
				RETURNING id
				""")
				.param("key", UUID.randomUUID().toString())
				.param("userId", userId)
				.param("styleTagId", styleTagId)
				.query(Long.class)
				.single();
	}

	static String hexToken() {
		String unique = UUID.randomUUID().toString().replace("-", "");
		return unique + unique;
	}
}
