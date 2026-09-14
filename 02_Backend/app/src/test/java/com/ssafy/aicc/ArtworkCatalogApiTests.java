package com.ssafy.aicc;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ArtworkCatalogApiTests {

	private static final AtomicInteger SEQUENCE = new AtomicInteger();

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbcClient;

	@Test
	void returnsFixedStylesWithOnlyPublicWorkCounts() throws Exception {
		long styleId = tagId("style-1");
		long visibleArtworkId = insertArtwork("ACTIVE", false);
		long hiddenArtworkId = insertArtwork("ACTIVE", true);
		long pendingArtworkId = insertArtwork("UPLOAD_PENDING", false);
		assignTag(visibleArtworkId, styleId, true);
		assignTag(hiddenArtworkId, styleId, true);
		assignTag(pendingArtworkId, styleId, true);

		mockMvc.perform(get("/api/styles"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(8)))
				.andExpect(jsonPath("$.data[0].name").value("사실적"))
				.andExpect(jsonPath("$.data[0].slug").value("style-1"))
				.andExpect(jsonPath("$.data[0].sortOrder").value(0))
				.andExpect(jsonPath("$.data[0].isActive").value(true))
				.andExpect(jsonPath("$.data[0].workCount").value(1));
	}

	@Test
	void suggestsOnlyHashtagsCoOccurringWithEverySelectedTag() throws Exception {
		long night = insertHashtag("야경");
		long city = insertHashtag("도시");
		long neon = insertHashtag("네온");
		long rain = insertHashtag("비");

		long matching = insertArtwork("ACTIVE", false);
		assignTag(matching, night, false);
		assignTag(matching, city, false);
		assignTag(matching, neon, false);

		long missingCity = insertArtwork("ACTIVE", false);
		assignTag(missingCity, night, false);
		assignTag(missingCity, rain, false);

		long hidden = insertArtwork("ACTIVE", true);
		assignTag(hidden, night, false);
		assignTag(hidden, city, false);
		assignTag(hidden, rain, false);

		mockMvc.perform(get("/api/tags/suggest").param("with", "#야경, 도시"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data", hasSize(1)))
				.andExpect(jsonPath("$.data[0].tag").value("네온"))
				.andExpect(jsonPath("$.data[0].count").value(1));
	}

	@Test
	void rejectsMoreThanTenSelectedHashtags() throws Exception {
		mockMvc.perform(get("/api/tags/suggest")
					.param("with", "a,b,c,d,e,f,g,h,i,j,k"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void returnsOnlyPublicWorksMatchingStyleAndEveryHashtag() throws Exception {
		long styleId = tagId("style-1");
		long night = insertHashtag("night");
		long city = insertHashtag("city");

		long matching = insertArtwork("ACTIVE", false);
		assignTag(matching, styleId, true);
		assignTag(matching, night, false);
		assignTag(matching, city, false);

		long missingTag = insertArtwork("ACTIVE", false);
		assignTag(missingTag, styleId, true);
		assignTag(missingTag, night, false);

		long hidden = insertArtwork("ACTIVE", true);
		assignTag(hidden, styleId, true);
		assignTag(hidden, night, false);
		assignTag(hidden, city, false);

		mockMvc.perform(get("/api/works")
					.param("style", String.valueOf(styleId))
					.param("tags", "night,city")
					.param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items", hasSize(1)))
				.andExpect(jsonPath("$.data.items[0].workId").value(String.valueOf(matching)))
				.andExpect(jsonPath("$.data.items[0].thumbUrl").isString())
				.andExpect(jsonPath("$.data.items[0].thumbUrl").value(org.hamcrest.Matchers.containsString("X-Amz-Signature")))
				.andExpect(jsonPath("$.data.items[0].styleId").value(String.valueOf(styleId)))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.hasNext").value(false));
	}

	@Test
	void rejectsUnsupportedSortAndMalformedCursor() throws Exception {
		mockMvc.perform(get("/api/works").param("sort", "rating"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mockMvc.perform(get("/api/works").param("cursor", "not-a-cursor"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private long tagId(String code) {
		return jdbcClient.sql("SELECT id FROM tags WHERE category = 'STYLE' AND code = :code")
				.param("code", code)
				.query(Long.class)
				.single();
	}

	private long insertHashtag(String value) {
		return jdbcClient.sql("""
				INSERT INTO tags (category, code, display_name)
				VALUES ('HASHTAG', :code, :displayName)
				RETURNING id
				""")
				.param("code", value)
				.param("displayName", value)
				.query(Long.class)
				.single();
	}

	private long insertArtwork(String status, boolean hidden) {
		int sequence = SEQUENCE.incrementAndGet();
		long creatorId = jdbcClient.sql("""
				INSERT INTO users (nickname)
				VALUES (:nickname)
				RETURNING id
				""")
				.param("nickname", "catalog-user-" + sequence)
				.query(Long.class)
				.single();

		boolean completed = !"UPLOAD_PENDING".equals(status);
		return jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, hidden, hidden_at, image_object_key,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (
				    :creatorId, :title, :status, :hidden,
				    CASE WHEN :hidden THEN CURRENT_TIMESTAMP ELSE NULL END,
				    :objectKey,
				    CASE WHEN :completed THEN 'image/png' ELSE NULL END,
				    CASE WHEN :completed THEN 1048576 ELSE NULL END,
				    CASE WHEN :completed THEN 1024 ELSE NULL END,
				    CASE WHEN :completed THEN 1024 ELSE NULL END,
				    CASE WHEN :completed THEN :imageHash ELSE NULL END,
				    CURRENT_TIMESTAMP + INTERVAL '15 minutes',
				    CASE WHEN :completed THEN CURRENT_TIMESTAMP ELSE NULL END
				)
				RETURNING id
				""")
				.param("creatorId", creatorId)
				.param("title", "catalog artwork " + sequence)
				.param("status", status)
				.param("hidden", hidden)
				.param("completed", completed)
				.param("objectKey", "works/catalog/" + sequence + ".png")
				.param("imageHash", "%064x".formatted(sequence))
				.query(Long.class)
				.single();
	}

	private void assignTag(long artworkId, long tagId, boolean primaryStyle) {
		jdbcClient.sql("""
				INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
				VALUES (:artworkId, :tagId, :primaryStyle, 'USER')
				""")
				.param("artworkId", artworkId)
				.param("tagId", tagId)
				.param("primaryStyle", primaryStyle)
				.update();
	}
}
