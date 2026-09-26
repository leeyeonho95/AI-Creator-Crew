package com.ssafy.aicc;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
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

		// 활성 화풍은 7종이다. V10 이 style-7(사이버·SF)·style-8(빈티지·레트로)을
		// active = false 로 내리고 pixel-art 를 추가했다(a3cf54b).
		// 행을 지우지 않고 비활성화만 했으므로 과거 작품의 태그 참조는 그대로 살아 있고,
		// GET /api/styles 는 active 인 것만 돌려준다.
		mockMvc.perform(get("/api/styles"))
				.andExpect(status().isOk())
				// V10 이 활성 7종으로 줄이고 픽셀 아트를 더했다. style-7·style-8 은 과거 참조 무결성을
				// 위해 행만 남기고 active=false 가 됐으며, 카탈로그 쿼리가 활성만 고르므로 7행이다.
				//
				// 표시명은 V12 가 정본이다. V10 이 줄여 쓴 것을 FastAPI vocabulary 0.2 에 맞춰
				// 되돌렸다 — 애니→애니메이션풍 · 수채화→수채·회화 · 그래픽→미니멀·그래픽.
				.andExpect(jsonPath("$.data", hasSize(7)))
				.andExpect(jsonPath("$.data[0].name").value("사실적"))
				.andExpect(jsonPath("$.data[0].slug").value("style-1"))
				.andExpect(jsonPath("$.data[0].sortOrder").value(0))
				.andExpect(jsonPath("$.data[0].isActive").value(true))
				.andExpect(jsonPath("$.data[0].workCount").value(1))
				// sort_order 0~6: 사실적·애니메이션풍·일러스트·수채·회화·3D 렌더·미니멀·그래픽·픽셀 아트
				.andExpect(jsonPath("$.data[1].slug").value("style-3"))
				.andExpect(jsonPath("$.data[1].name").value("애니메이션풍"))
				.andExpect(jsonPath("$.data[2].slug").value("style-2"))
				.andExpect(jsonPath("$.data[2].name").value("일러스트"))
				// V10 은 code 를 pixel-art 로 넣었지만 V12 가 style-9 로 정정했다.
				// FastAPI vocabulary 의 정식 code 가 그쪽이다.
				.andExpect(jsonPath("$.data[6].slug").value("style-9"))
				.andExpect(jsonPath("$.data[6].name").value("픽셀 아트"))
				// 비활성 style-7·style-8 은 목록에 없다.
				.andExpect(jsonPath("$.data[*].slug", not(hasItem("style-7"))))
				.andExpect(jsonPath("$.data[*].slug", not(hasItem("style-8"))))
				.andExpect(jsonPath("$.data[*].isActive", everyItem(is(true))));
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

	/** `rating`은 커밋 7-5에서 지원 대상이 됐다. 그 외 값은 여전히 거절한다. */
	@Test
	void rejectsUnsupportedSortAndMalformedCursor() throws Exception {
		mockMvc.perform(get("/api/works").param("sort", "oldest"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mockMvc.perform(get("/api/works").param("cursor", "not-a-cursor"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		mockMvc.perform(get("/api/works").param("sort", "rating").param("cursor", "not-a-cursor"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		// "not-a-cursor"는 유효한 base64url이라 디코딩까지는 성공한다. 디코딩은 되지만 시각 파싱이
		// 실패하는 값은 다른 경로를 타므로 따로 확인한다 — OffsetDateTime.parse는
		// IllegalArgumentException이 아닌 DateTimeParseException을 던진다.
		mockMvc.perform(get("/api/works").param("cursor", "enp6fDE"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void returnsPublicWorkDetailWithoutLeakingPrivatePrompt() throws Exception {
		long primaryStyle = tagId("style-1");
		long secondaryStyle = tagId("style-2");
		long hashtag = insertHashtag("야경");
		long artworkId = insertArtwork("ACTIVE", false);
		assignTag(artworkId, primaryStyle, true);
		assignTag(artworkId, secondaryStyle, false);
		assignTag(artworkId, hashtag, false);
		markCreatorAsMentor(artworkId);
		insertMetadata(artworkId, "PRIVATE");

		mockMvc.perform(get("/api/works/{workId}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(artworkId)))
				.andExpect(jsonPath("$.data.creator.userId").isString())
				.andExpect(jsonPath("$.data.creator.isMentor").value(true))
				.andExpect(jsonPath("$.data.styleId").value(String.valueOf(primaryStyle)))
				.andExpect(jsonPath("$.data.subStyleIds[0]").value(String.valueOf(secondaryStyle)))
				.andExpect(jsonPath("$.data.hashtags[0]").value("야경"))
				.andExpect(jsonPath("$.data.rating").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.matchCount").value(0))
				.andExpect(jsonPath("$.data.prompt.visibility").value("private"))
				.andExpect(jsonPath("$.data.prompt.text").doesNotExist())
				.andExpect(jsonPath("$.data.status").value("approved"))
				.andExpect(jsonPath("$.data.isMine").value(false));
	}

	/**
	 * 창작자 사진을 같이 보낸다.
	 *
	 * <p><b>전에는 이 칸이 늘 {@code null} 이었다.</b> {@code ArtworkCatalogService} 가
	 * 사진 자리에 null 을 박아 뒀다. 그래서 프로필에서 사진을 바꿔도 작품 상세의
	 * 동그라미는 비어 있었고, 사용자에게는 「바꾼 사진이 반영되지 않는다」로 보였다.
	 *
	 * <p>주소는 <b>서명된 것</b>이라 그대로 비교하지 않는다. 비공개 버킷이고 서명에는
	 * 만료 시각이 들어가 매번 달라진다. 키가 들어 있는지만 본다.
	 */
	@Test
	void sendsTheCreatorsProfileImage() throws Exception {
		long artworkId = insertArtwork("ACTIVE", false);
		assignTag(artworkId, tagId("style-1"), true);
		String key = setCreatorProfileImage(artworkId);

		mockMvc.perform(get("/api/works/{workId}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.creator.profileImage")
						.value(org.hamcrest.Matchers.containsString(key)));
	}

	/** 안 올린 사람은 null 이다. 화면이 닉네임 첫 글자로 떨어진다 — 0 이나 빈 문자열이 아니다 */
	@Test
	void sendsNullWhenTheCreatorHasNoProfileImage() throws Exception {
		long artworkId = insertArtwork("ACTIVE", false);
		assignTag(artworkId, tagId("style-1"), true);

		mockMvc.perform(get("/api/works/{workId}", artworkId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.creator.profileImage")
						.value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void hidesNonPublicWorkDetail() throws Exception {
		long styleId = tagId("style-1");
		long hiddenArtworkId = insertArtwork("ACTIVE", true);
		assignTag(hiddenArtworkId, styleId, true);

		mockMvc.perform(get("/api/works/{workId}", hiddenArtworkId))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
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
				.param("nickname", "cat-" + sequence)
				.query(Long.class)
				.single();

		boolean completed = !"UPLOAD_PENDING".equals(status);
		return jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id, title, status, origin, hidden, hidden_at, image_object_key,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (
				    :creatorId, :title, :status, 'UPLOADED', :hidden,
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

	/** 창작자에게 사진을 붙이고 그 키를 돌려준다. 키 모양은 {@code ProfileImageService} 와 같다 */
	private String setCreatorProfileImage(long artworkId) {
		String key = "avatars/cat-" + SEQUENCE.incrementAndGet() + ".png";
		jdbcClient.sql("""
				UPDATE users
				SET profile_image = :key
				WHERE id = (SELECT creator_id FROM artworks WHERE id = :artworkId)
				""")
				.param("key", key)
				.param("artworkId", artworkId)
				.update();
		return key;
	}

	private void markCreatorAsMentor(long artworkId) {
		jdbcClient.sql("""
				UPDATE users
				SET is_mentor = true
				WHERE id = (SELECT creator_id FROM artworks WHERE id = :artworkId)
				""")
				.param("artworkId", artworkId)
				.update();
	}

	private void insertMetadata(long artworkId, String visibility) {
		jdbcClient.sql("""
				INSERT INTO artwork_generation_metadata (
				    artwork_id, prompt, model_name, prompt_visibility, prompt_price_raw
				)
				VALUES (
				    :artworkId, 'secret prompt', 'test-model', :visibility,
				    CASE WHEN :visibility = 'FOR_SALE' THEN 100 ELSE NULL END
				)
				""")
				.param("artworkId", artworkId)
				.param("visibility", visibility)
				.update();
	}
}
