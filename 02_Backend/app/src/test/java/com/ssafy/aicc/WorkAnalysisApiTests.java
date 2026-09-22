package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * `GET /api/works/{workId}/analysis` — 특히 <b>`classification` 블록</b>.
 *
 * <p>등록 화면이 이 블록을 읽는다(프론트 `ClassificationSchema`). 거의 모든 칸이 필수라
 * 하나라도 빠지면 zod 가 응답 전체를 버리고 화면이 오류가 된다. 그래서 값보다 먼저
 * <b>칸이 다 있는지</b>를 단정한다.
 *
 * <p>기존 칸(`jobStatus`·`retryable` 등)은 운영 진단용이다. 이번 변경이 그것들을
 * 건드리지 않았는지도 같이 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WorkAnalysisApiTests {

	private static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime());

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;
	private long otherUserId;
	private long styleTagId;
	private long moodTagId;

	@BeforeEach
	void seed() {
		userId = insertUser();
		otherUserId = insertUser();
		styleTagId = styleTag();
		moodTagId = hashtagTag();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM ai_analysis_job_tags WHERE analysis_job_id IN ("
						+ " SELECT id FROM ai_analysis_jobs WHERE artwork_id IN ("
						+ " SELECT id FROM artworks WHERE creator_id IN (:a, :b)))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM ai_analysis_jobs WHERE artwork_id IN ("
						+ " SELECT id FROM artworks WHERE creator_id IN (:a, :b))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN ("
						+ " SELECT id FROM artworks WHERE creator_id IN (:a, :b))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
	}

	/**
	 * <b>분석 전.</b> 화면이 폴링을 시작하는 상태다.
	 *
	 * <p>`primary` 가 null 이어도 <b>칸은 있어야 한다.</b> 키가 사라지면 zod 가
	 * Required 로 실패한다 — nullable 과 optional 은 다르다.
	 */
	@Test
	void fillsTheBlockEvenBeforeAnalysisFinishes() throws Exception {
		long workId = pendingArtwork(userId);

		mockMvc.perform(analysis(workId, userId))
				.andExpect(status().isOk())
				// 기존 칸이 그대로다 — 운영 진단이 이걸 본다.
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(workId)))
				.andExpect(jsonPath("$.data.artworkStatus").value("ANALYSIS_PENDING"))
				.andExpect(jsonPath("$.data.jobStatus").value("QUEUED"))
				.andExpect(jsonPath("$.data.retryable").value(false))
				// 새 블록. 화면 스키마의 여섯 칸이 전부 있어야 한다.
				.andExpect(jsonPath("$.data.classification").exists())
				.andExpect(jsonPath("$.data.classification")
						.value(Matchers.hasKey("primary")))
				.andExpect(jsonPath("$.data.classification.primary")
						.value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.classification.candidates").isArray())
				.andExpect(jsonPath("$.data.classification.secondary").isArray())
				.andExpect(jsonPath("$.data.classification.tags").isArray())
				.andExpect(jsonPath("$.data.classification.safety.verdict").value("review"))
				.andExpect(jsonPath("$.data.classification.styleChangeLeft").value(1));
	}

	/**
	 * <b>분석 후.</b> 대표 화풍과 확신도가 채워진다.
	 *
	 * <p>확신도는 `artwork_tags` 가 아니라 <b>분석 잡</b>에서 온다. 그쪽에만 값이 있다.
	 */
	@Test
	void servesThePrimaryStyleWithItsConfidence() throws Exception {
		long workId = analyzedArtwork(userId, "0.9992");

		mockMvc.perform(analysis(workId, userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.artworkStatus").value("ACTIVE"))
				.andExpect(jsonPath("$.data.classification.primary.styleId").isString())
				.andExpect(jsonPath("$.data.classification.primary.confidence").value(0.9992))
				// 대표가 아닌 태그는 secondary 로 간다.
				.andExpect(jsonPath("$.data.classification.secondary").isNotEmpty())
				.andExpect(jsonPath("$.data.classification.tags").isNotEmpty())
				// 후보는 저장하지 않는다. 화면은 빈 배열을 「서버가 확신함」으로 읽는다.
				.andExpect(jsonPath("$.data.classification.candidates").isEmpty());
	}

	/**
	 * 사용자가 직접 고른 대표 화풍은 분석 잡에 없다. 그때 확신도는 1.0 이다 —
	 * 0 으로 주면 화면이 「AI 가 자신 없어 한다」로 그린다.
	 */
	@Test
	void treatsAManuallyChosenStyleAsCertain() throws Exception {
		long workId = analyzedArtwork(userId, null);

		mockMvc.perform(analysis(workId, userId))
				.andExpect(jsonPath("$.data.classification.primary.confidence").value(1.0));
	}

	/** 남의 작품은 404 다. 403 이면 그 id 가 있다는 사실이 샌다. */
	@Test
	void hidesSomeoneElsesWork() throws Exception {
		long workId = pendingArtwork(userId);

		mockMvc.perform(analysis(workId, otherUserId))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void requiresAuthentication() throws Exception {
		long workId = pendingArtwork(userId);
		mockMvc.perform(get("/api/works/{id}/analysis", workId))
				.andExpect(status().isUnauthorized());
	}

	private MockHttpServletRequestBuilder analysis(long workId, long actorId) {
		return get("/api/works/{id}/analysis", workId).with(authentication(actor(actorId)));
	}

	/** 업로드 직후 상태. 잡은 QUEUED 이고 태그가 아직 없다. */
	private long pendingArtwork(long creatorId) {
		long workId = insertArtwork(creatorId, "ANALYSIS_PENDING");
		insertJob(workId, "QUEUED");
		return workId;
	}

	/**
	 * 분석이 끝난 상태.
	 *
	 * @param confidence null 이면 분석 잡에 태그를 안 남긴다 — 사용자가 직접 고른 경우다
	 */
	private long analyzedArtwork(long creatorId, String confidence) {
		long workId = insertArtwork(creatorId, "ACTIVE");
		long jobId = insertJob(workId, "SUCCEEDED");
		// 작품에 적용된 태그. 대표 화풍 하나 + 해시태그 하나.
		link(workId, styleTagId, true);
		link(workId, moodTagId, false);
		if (confidence != null) {
			jdbc.sql("INSERT INTO ai_analysis_job_tags (analysis_job_id, tag_id, axis, confidence)"
							+ " VALUES (:jobId, :tagId, 'STYLE', CAST(:conf AS numeric))")
					.param("jobId", jobId).param("tagId", styleTagId).param("conf", confidence)
					.update();
		}
		return workId;
	}

	/**
	 * 끝난 잡은 completed_at 과 response_payload 가 있어야 한다
	 * (ck_ai_analysis_jobs_lifecycle · ck_ai_analysis_jobs_success_payload).
	 * 상태만 바꾸면 INSERT 가 튕긴다.
	 */
	private long insertJob(long artworkId, String status) {
		boolean done = "SUCCEEDED".equals(status) || "FAILED".equals(status);
		return jdbc.sql("INSERT INTO ai_analysis_jobs (artwork_id, revision, request_id, status,"
						+ " tagging_status, moderation_decision, completed_at, response_payload)"
						+ " VALUES (:artworkId, 1, CAST(:key AS uuid), :status, :tagging, :decision,"
						+ " CASE WHEN :done THEN CURRENT_TIMESTAMP ELSE NULL END,"
						+ " CASE WHEN :done THEN CAST(:payload AS jsonb) ELSE NULL END) RETURNING id")
				.param("artworkId", artworkId)
				.param("key", UUID.randomUUID().toString())
				.param("status", status)
				.param("tagging", done ? "ok" : null)
				.param("decision", done ? "review" : null)
				.param("done", done)
				.param("payload", "{}")
				.query(Long.class).single();
	}

	private void link(long artworkId, long tagId, boolean primary) {
		jdbc.sql("INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)"
						+ " VALUES (:a, :t, :p, 'AI')")
				.param("a", artworkId).param("t", tagId).param("p", primary).update();
	}

	private long insertArtwork(long creatorId, String status) {
		String objectKey = "works/analysis-test/" + SEQUENCE.incrementAndGet() + ".png";
		return jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, image_object_key,"
						+ " image_content_type, image_size_bytes, image_width, image_height,"
						+ " image_sha256_hash, upload_expires_at, upload_completed_at) VALUES (:creatorId,"
						+ " '분석 점검', :status, 'UPLOADED', :objectKey, 'image/png', 1000, 1024, 1024,"
						+ " :hash, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("creatorId", creatorId)
				.param("status", status)
				.param("objectKey", objectKey)
				.param("hash", "%064x".formatted(SEQUENCE.incrementAndGet()))
				.query(Long.class).single();
	}

	private long styleTag() {
		return jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
	}

	/** 대표가 아닌 태그가 secondary 로 가는지 보려면 STYLE 이 아닌 것이 하나 필요하다. */
	private long hashtagTag() {
		return jdbc.sql("INSERT INTO tags (category, code, display_name) VALUES ('HASHTAG',"
						+ " :code, '분석점검태그') RETURNING id")
				.param("code", "analysis-" + SEQUENCE.incrementAndGet())
				.query(Long.class).single();
	}

	private long insertUser() {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "분석-" + UUID.randomUUID().toString().substring(0, 6))
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
