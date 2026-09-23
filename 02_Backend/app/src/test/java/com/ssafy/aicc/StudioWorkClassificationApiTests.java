package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * `GET /api/studio/works/{workId}/classification` — 등록 확인 화면이 읽는다.
 *
 * <p><b>이게 없어서 생긴 일.</b> 스튜디오에서 만든 그림을 등록하려고 넘어가면 이 경로가
 * 404 였고, 화면은 「분류 결과를 가져오지 못했습니다」만 띄우고 <b>등록 자체가 막혔다</b>
 * ({@code UploadReviewPage} 의 {@code fromStudio} 분기).
 *
 * <p>같은 값을 {@code GET /api/works/{workId}/analysis} 도 준다. 이 경로는 그 블록만 꺼내
 * 화면이 부르는 이름으로 내보내는 별칭이다 — 두 곳에서 따로 만들지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StudioWorkClassificationApiTests {

	private static final String PATH = "/api/studio/works/{workId}/classification";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	/**
	 * 분석이 아직 안 끝난 그림.
	 *
	 * <p>스튜디오는 그림이 나오자마자 등록 화면으로 넘어간다. 분석은 그 뒤에 도는 경우가
	 * 많으므로 <b>이 상태가 정상 경로다.</b> {@code primary} 가 null 이면 화면은
	 * 「AI 가 판단하지 못함」으로 읽고 사용자가 직접 고른다 — 기다리게 하지 않는다.
	 */
	@Test
	void answersEvenBeforeTheAnalysisFinishes() throws Exception {
		long userId = user();
		long workId = pendingArtwork(userId);

		mockMvc.perform(get(PATH, workId).with(authentication(actor(userId))))
				.andExpect(status().isOk())
				// 화면 계약(`ClassificationSchema`)의 칸이 전부 있어야 zod 파싱이 통과한다.
				.andExpect(jsonPath("$.data").value(Matchers.hasKey("primary")))
				.andExpect(jsonPath("$.data.primary").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.candidates").isArray())
				.andExpect(jsonPath("$.data.secondary").isArray())
				.andExpect(jsonPath("$.data.tags").isArray())
				.andExpect(jsonPath("$.data.safety.verdict").value("review"))
				.andExpect(jsonPath("$.data.styleChangeLeft").value(1));
	}

	/** 남의 그림은 없는 것과 같다. 존재 여부를 알려 줄 이유가 없다. */
	@Test
	void hidesSomeoneElsesWork() throws Exception {
		long owner = user();
		long workId = pendingArtwork(owner);

		mockMvc.perform(get(PATH, workId).with(authentication(actor(user()))))
				.andExpect(status().isNotFound());
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get(PATH, 1)).andExpect(status().isUnauthorized());
	}

	// ── 거들기 ────────────────────────────────────────────────

	private long user() {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "분류-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	/**
	 * 분석 대기 중인 작품 하나.
	 *
	 * <p>{@code ck_artworks_upload_state} 가 업로드가 끝난 상태에 치수·해시까지 요구한다.
	 * 하나라도 비우면 INSERT 가 거절된다.
	 */
	private long pendingArtwork(long userId) {
		long artworkId = jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (:u, '스튜디오 그림', 'GENERATED', 'ANALYSIS_PENDING', :k, 'x.png',
				        'image/png', 1024, 1024, 1024, :h,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id""")
				.param("u", userId).param("k", "works/" + userId + "/" + UUID.randomUUID() + ".png")
				// uk_artworks_creator_image_hash 가 있다. 작품마다 달라야 한다.
				.param("h", String.format("%064x", userId))
				.query(Long.class).single();
		// 화면이 이 경로를 부를 때는 이미 분석 잡이 걸려 있다.
		jdbc.sql("""
				INSERT INTO ai_analysis_jobs (artwork_id, revision, request_id, status)
				VALUES (:a, 1, gen_random_uuid(), 'QUEUED')""")
				.param("a", artworkId).update();
		return artworkId;
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
