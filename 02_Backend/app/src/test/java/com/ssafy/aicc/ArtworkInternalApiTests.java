package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;

/**
 * Artwork 내부 API 계약(MSA 3a) — 요약 단건·배치와 Studio 생성물 등록.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "aicc.artwork.internal-api.key=artwork-test-key")
@AutoConfigureMockMvc
class ArtworkInternalApiTests {

	private static final String KEY = "artwork-test-key";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ArtworkObjectStorage objectStorage;

	private long creatorId;
	private long artworkId;
	private long styleId;
	private final List<Long> created = new ArrayList<>();

	@BeforeEach
	void seed() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		creatorId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "ai" + suffix).query(Long.class).single();
		styleId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' AND active = true ORDER BY id LIMIT 1")
				.query(Long.class).single();
		artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, image_object_key, image_content_type, image_size_bytes,
				    image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
				VALUES (:creatorId, '새벽', 'ACTIVE', 'UPLOADED', false, :key, 'image/png', 1048576, 1024, 768,
				        :hash, CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id
				""").param("creatorId", creatorId).param("key", "works/ai/" + suffix + ".png")
				.param("hash", "%064x".formatted(Math.abs(suffix.hashCode()))).query(Long.class).single();
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source) VALUES (:a, :t, true, 'USER')")
				.param("a", artworkId).param("t", styleId).update();
		created.add(artworkId);
	}

	@AfterEach
	void cleanUp() {
		for (long id : created) {
			jdbc.sql("DELETE FROM ai_analysis_jobs WHERE artwork_id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artworks WHERE id = :id").param("id", id).update();
			jdbc.sql("DELETE FROM artwork_outbox WHERE aggregate_id = :id").param("id", Long.toString(id)).update();
			jdbc.sql("DELETE FROM artwork_event_state WHERE artwork_id = :id").param("id", id).update();
		}
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", creatorId).update();
	}

	@Test
	void returnsASummaryOrNotFound() throws Exception {
		mockMvc.perform(get("/internal/v1/artworks/{id}/summary", artworkId).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.artworkId").value(Long.toString(artworkId)))
				.andExpect(jsonPath("$.data.creatorId").value(Long.toString(creatorId)))
				.andExpect(jsonPath("$.data.title").value("새벽"))
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.hidden").value(false))
				.andExpect(jsonPath("$.data.primaryStyleId").value(Long.toString(styleId)))
				.andExpect(jsonPath("$.data.width").value(1024))
				.andExpect(jsonPath("$.data.height").value(768));

		mockMvc.perform(get("/internal/v1/artworks/{id}/summary", Long.MAX_VALUE).header("X-Internal-Api-Key", KEY))
				.andExpect(status().isNotFound());
	}

	/** 없는 번호는 빠지고, 같은 번호는 한 번만 온다. 상한을 넘거나 목록이 없으면 400 */
	@Test
	void batchGetsSummaries() throws Exception {
		batch("{\"artworkIds\":[" + artworkId + ",\"" + artworkId + "\"," + Long.MAX_VALUE + "]}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].artworkId").value(Long.toString(artworkId)));

		String tooMany = IntStream.rangeClosed(1, 101).mapToObj(Integer::toString)
				.reduce((a, b) -> a + "," + b).orElseThrow();
		batch("{\"artworkIds\":[" + tooMany + "]}").andExpect(status().isBadRequest());
		batch("{}").andExpect(status().isBadRequest());
		batch("{\"artworkIds\":[null]}").andExpect(status().isBadRequest());
		batch("{\"artworkIds\":[]}").andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
	}

	/** 키가 없거나 틀리면 어떤 경로 모양으로 와도 답하지 않고, 등록도 일어나지 않는다 */
	@Test
	void rejectsCallsWithoutTheKey() throws Exception {
		stubGeneratedImage("works/generated/nokey.png");
		for (String path : List.of("/internal/v1/artworks/" + artworkId + "/summary",
				"/%69nternal/v1/artworks/" + artworkId + "/summary",
				"/internal;a=b/v1/artworks/" + artworkId + "/summary")) {
			int status = mockMvc.perform(get(URI.create(path))).andReturn().getResponse().getStatus();
			assertThat(status).as(path).isIn(400, 401, 403, 404);
		}
		mockMvc.perform(get("/internal/v1/artworks/{id}/summary", artworkId).header("X-Internal-Api-Key", "wrong"))
				.andExpect(status().isUnauthorized());
		for (String path : List.of("/internal/v1/artworks/generated", "/%69nternal/v1/artworks/generated",
				"/internal;a=b/v1/artworks/generated")) {
			int status = mockMvc.perform(post(URI.create(path)).contentType(MediaType.APPLICATION_JSON)
					.content(generated("works/generated/nokey.png"))).andReturn().getResponse().getStatus();
			assertThat(status).as(path).isIn(400, 401, 403, 404);
		}
		assertThat(jdbc.sql("SELECT count(*) FROM artworks WHERE image_object_key = 'works/generated/nokey.png'")
				.query(Long.class).single()).isZero();
	}

	/**
	 * 생성물은 미출품(숨김) 작품으로 들어가고 AI 분석이 줄 선다. 같은 객체 키로 다시 부르면(Studio 의 등록 재시도,
	 * MSA 5단계) 객체를 다시 읽지 않고 처음과 같은 답을 준다. 키가 달라도 같은 바이트면 같은 번호를 reused=true 로
	 * 준다. CSRF 토큰 없이 부른다(서비스 간 호출).
	 */
	@Test
	void registersAGeneratedArtworkIdempotently() throws Exception {
		stubGeneratedImage("works/generated/a.png");

		String first = registerGenerated("works/generated/a.png")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.reused").value(false))
				.andReturn().getResponse().getContentAsString();
		long generatedId = Long.parseLong(first.replaceAll(".*\"artworkId\":(\\d+).*", "$1"));
		created.add(generatedId);

		Map<String, Object> row = jdbc.sql("""
				SELECT a.status, a.hidden, a.origin, a.image_width, g.prompt_visibility,
				       (SELECT count(*) FROM ai_analysis_jobs j WHERE j.artwork_id = a.id) AS jobs
				  FROM artworks a JOIN artwork_generation_metadata g ON g.artwork_id = a.id
				 WHERE a.id = :id
				""").param("id", generatedId).query().singleRow();
		assertThat(row.get("status")).isEqualTo("ANALYSIS_PENDING");
		assertThat(row.get("hidden")).isEqualTo(true);
		assertThat(row.get("origin")).isEqualTo("GENERATED");
		assertThat(row.get("image_width")).isEqualTo(64);
		assertThat(row.get("prompt_visibility")).isEqualTo("PRIVATE");
		assertThat(((Number) row.get("jobs")).intValue()).isOne();

		registerGenerated("works/generated/a.png")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.artworkId").value(generatedId))
				.andExpect(jsonPath("$.data.reused").value(false));
		verify(objectStorage, times(1)).read(eq("works/generated/a.png"), anyLong());

		stubGeneratedImage("works/generated/a-again.png");
		registerGenerated("works/generated/a-again.png")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.artworkId").value(generatedId))
				.andExpect(jsonPath("$.data.reused").value(true));
		assertThat(jdbc.sql("SELECT count(*) FROM ai_analysis_jobs WHERE artwork_id = :id").param("id", generatedId)
				.query(Long.class).single()).isOne();

		// 남의 작품 키로는 등록되지 않는다
		postGenerated(generated("works/generated/a.png").replace("\"creatorId\":" + creatorId,
				"\"creatorId\":" + (creatorId + 1_000_000)))
				.andExpect(status().isConflict());
	}

	@Test
	void rejectsUnreadableImagesAndBrokenRequests() throws Exception {
		when(objectStorage.read(eq("works/generated/missing.png"), anyLong()))
				.thenThrow(new IllegalStateException("NoSuchKey"));
		registerGenerated("works/generated/missing.png").andExpect(status().isConflict());

		postGenerated("{\"creatorId\":0,\"objectKey\":\"works/generated/a.png\",\"title\":\"t\",\"prompt\":\"p\","
				+ "\"modelName\":\"m\"}").andExpect(status().isBadRequest());
		postGenerated(generated("works/../etc/passwd")).andExpect(status().isBadRequest());
		postGenerated(generated("works/generated/a.png").replace("\"title\":\"노을\"", "\"title\":\"" + "가".repeat(151) + "\""))
				.andExpect(status().isBadRequest());
		postGenerated("").andExpect(status().isBadRequest());
	}

	// ── 거들기 ──────────────────────────────────────────────

	private ResultActions batch(String body) throws Exception {
		return mockMvc.perform(post("/internal/v1/artworks/summaries:batch-get").header("X-Internal-Api-Key", KEY)
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions registerGenerated(String objectKey) throws Exception {
		return postGenerated(generated(objectKey));
	}

	private ResultActions postGenerated(String body) throws Exception {
		return mockMvc.perform(post("/internal/v1/artworks/generated")
						.header("X-Internal-Api-Key", KEY)
						.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String generated(String objectKey) {
		return """
				{"creatorId":%d,"objectKey":"%s","title":"노을","prompt":"노을 지는 바다","modelName":"test-model",
				 "seed":"42","width":64,"height":48}
				""".formatted(creatorId, objectKey);
	}

	private void stubGeneratedImage(String objectKey) throws Exception {
		BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
		image.setRGB(1, 1, (int) (creatorId & 0xFFFFFF));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		byte[] bytes = out.toByteArray();
		when(objectStorage.read(eq(objectKey), anyLong()))
				.thenReturn(new ArtworkObjectStorage.StoredObject(bytes, "image/png", bytes.length));
	}
}
