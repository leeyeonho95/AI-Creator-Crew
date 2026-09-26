package com.ssafy.aicc;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 멘토 찾기의 Evaluation 조각 내부 API(6단계 정책 2). mentoring-service 가 이것으로 성적 자격·화풍별 성적·대표작을 받는다 — 규칙은 창작자
 * 랭킹과 같다(20경기 이상 작품이 한 화풍에 3장). 키가 틀리면 401, 범위를 넘는 요청은 400 이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"AICC_SERVICE_INTERNAL_KEY=mentor-key",
		"aicc.composition.internal.enabled=true"
})
@AutoConfigureMockMvc
class MentorDirectoryInternalApiTests {

	private static final String KEY = "mentor-key";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long qualifiedId;
	private long thinId;
	private long viewerId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		qualifiedId = insertUser("mq");
		thinId = insertUser("mt");
		viewerId = insertUser("mv");
		styleTagId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
		rated(qualifiedId, 1500);
		rated(qualifiedId, 1300);
		rated(qualifiedId, 1100);
		rated(thinId, 1500);
		rated(thinId, 1400);
	}

	@AfterEach
	void cleanUp() {
		for (long id : List.of(qualifiedId, thinId, viewerId)) {
			jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN"
					+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", id).update();
		}
	}

	@Test
	void listsQualifiedCreatorsAndTheirStandings() throws Exception {
		mockMvc.perform(get("/internal/v1/evaluation/mentor-candidates").header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.creatorIds", hasItem((int) qualifiedId)))
				.andExpect(jsonPath("$.data.creatorIds", not(hasItem((int) thinId))));
		mockMvc.perform(get("/internal/v1/evaluation/mentor-candidates?styleTagId={s}", styleTagId)
						.header("X-Internal-Api-Key", KEY))
				.andExpect(jsonPath("$.data.creatorIds", hasItem((int) qualifiedId)));

		mockMvc.perform(post("/internal/v1/evaluation/mentor-details:batch-get").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"creatorIds\":[%d,%d],\"viewerId\":%d,\"perCreator\":2,\"badges\":true}"
								.formatted(qualifiedId, thinId, viewerId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].creatorId").value((int) qualifiedId))
				// 상위 3작 평균 1300점 → GOLD. 배지는 봉인된 지난 시즌이 없어 0
				.andExpect(jsonPath("$.data.items[0].standings[0].scoreMilli").value(1_300_000))
				.andExpect(jsonPath("$.data.items[0].standings[0].tier").value("GOLD"))
				.andExpect(jsonPath("$.data.items[0].standings[0].badges").value(0))
				.andExpect(jsonPath("$.data.items[0].works.length()").value(2))
				.andExpect(jsonPath("$.data.items[0].works[0].ratingMilli").value(1_500_000))
				.andExpect(jsonPath("$.data.items[0].pickedByMe").value(0))
				// 자격이 없는 사람도 빈 성적으로 온다
				.andExpect(jsonPath("$.data.items[1].creatorId").value((int) thinId))
				.andExpect(jsonPath("$.data.items[1].standings.length()").value(0))
				.andExpect(jsonPath("$.data.items[1].works.length()").value(0));
	}

	@Test
	void refusesWrongKeysAndOversizedRequests() throws Exception {
		mockMvc.perform(get("/internal/v1/evaluation/mentor-candidates").header("X-Internal-Api-Key", "wrong"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/internal/v1/evaluation/mentor-details:batch-get").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"creatorIds\":[%d],\"viewerId\":%d,\"perCreator\":13}".formatted(qualifiedId, viewerId)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/internal/v1/evaluation/mentor-details:batch-get").header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"creatorIds\":[%d],\"perCreator\":1}".formatted(qualifiedId)))
				.andExpect(status().isBadRequest());
	}

	private void rated(long creatorId, int points) {
		String key = "works/mentor-directory/" + UUID.randomUUID() + ".png";
		long artworkId = jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden,"
						+ " image_object_key, image_content_type, image_size_bytes, image_width,"
						+ " image_height, image_sha256_hash, upload_expires_at, upload_completed_at)"
						+ " VALUES (:c, '멘토 조각', 'ACTIVE', 'UPLOADED', false, :k, 'image/png',"
						+ " 1000, 1024, 1024, :h, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("c", creatorId).param("k", key)
				.param("h", String.format("%064x", key.hashCode() & 0xffffffffL))
				.query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
						+ " VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleTagId).update();
		jdbc.sql("INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses,"
						+ " comparison_count, algorithm_version)"
						+ " VALUES (:a, :r, 20, 0, 20, 'elo-int-v1')")
				.param("a", artworkId).param("r", points * 1000L).update();
	}

	private long insertUser(String prefix) {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", prefix + "-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}
}
