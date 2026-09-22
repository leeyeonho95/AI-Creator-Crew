package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ArtworkUploadApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbcClient;

	/**
	 * 이 클래스는 @Transactional 이라 MockMvc 호출이 테스트 트랜잭션에 합류한다.
	 * JPA 변경은 영속성 컨텍스트에만 있고, **raw SQL 은 그걸 못 본다** —
	 * Hibernate 는 JPQL 앞에서는 자동 flush 하지만 JdbcClient 앞에서는 하지 않는다.
	 * DB 행을 직접 확인하기 전에 flush 가 필요하다.
	 */
	@Autowired
	private jakarta.persistence.EntityManager entityManager;

	@MockitoBean
	private ArtworkObjectStorage objectStorage;

	@Test
	void preparesPendingWorkAndPresignedPutForAuthenticatedUser() throws Exception {
		long userId = jdbcClient.sql("INSERT INTO users (nickname) VALUES ('upload-user') RETURNING id")
				.query(Long.class)
				.single();
		long primaryStyleId = jdbcClient.sql("SELECT id FROM tags WHERE code = 'style-1'")
				.query(Long.class)
				.single();
		OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(15);
		when(objectStorage.preparePut(anyString(), eq("image/png"), any()))
				.thenReturn(new ArtworkObjectStorage.UploadTarget(
						"http://localhost:9000/aicc-artworks/presigned",
						expiresAt,
						Map.of("Content-Type", "image/png")));

		var actor = new UsernamePasswordAuthenticationToken(
				new TestPrincipal(userId),
				null,
				List.of(new SimpleGrantedAuthority("ROLE_USER")));

		mockMvc.perform(post("/api/works")
					.with(authentication(actor))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{
							  "title": "여름밤 도시",
							  "description": "빛의 대비를 표현",
							  "prompt": "city at night",
							  "model": "test-model",
							  "promptVisibility": "PRIVATE",
							  "primaryStyleId": "%d",
							  "hashtags": ["야경", "도시"],
							  "file": {
							    "filename": "city.png",
							    "contentType": "image/png",
							    "sizeBytes": 2450123
							  }
							}
							""".formatted(primaryStyleId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.workId").isString())
				.andExpect(jsonPath("$.data.status").value("UPLOAD_PENDING"))
				.andExpect(jsonPath("$.data.upload.method").value("PUT"))
				.andExpect(jsonPath("$.data.upload.requiredHeaders.Content-Type").value("image/png"));
	}

	/**
	 * AI 분석을 끈 환경에서는 upload-complete 가 곧장 ACTIVE 로 끝난다.
	 *
	 * 이 테스트 클래스에는 {@code aicc.ai.enabled} 를 주지 않으므로 기본값 false 다.
	 * 그러면 잡을 꺼내는 {@code AiAnalysisWorker} 가 빈으로도 안 뜨므로,
	 * 넣기만 하고 끝내면 작품이 ANALYSIS_PENDING 에 영원히 갇힌다.
	 *   UPLOAD_PENDING → upload-complete → ACTIVE + ai_analysis_jobs.SUCCEEDED(disabled)
	 *
	 * **잡도 같이 본다.** 상태만 보면 잡을 안 만들어도 통과하는데,
	 * 잡이 없으면 GET /api/works/{id}/analysis 가 404 가 된다.
	 *
	 * AI 를 켠 흐름은 {@link ArtworkUploadWithAiAnalysisApiTests} 가 본다.
	 */
	@Test
	void publishesImmediatelyWhenAiAnalysisIsDisabled() throws Exception {
		long userId = jdbcClient.sql("INSERT INTO users (nickname) VALUES ('complete-u') RETURNING id")
				.query(Long.class)
				.single();
		byte[] image = png(1024, 1200);
		String objectKey = "works/complete-user/image.png";
		long workId = jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, upload_expires_at
				)
				VALUES (:creatorId, '완료 작품', 'UPLOADED', :objectKey, 'image.png', 'image/png', :size,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes')
				RETURNING id
				""")
				.param("creatorId", userId)
				.param("objectKey", objectKey)
				.param("size", image.length)
				.query(Long.class)
				.single();
		when(objectStorage.read(eq(objectKey), anyLong()))
				.thenReturn(new ArtworkObjectStorage.StoredObject(image, "image/png", image.length));
		var actor = new UsernamePasswordAuthenticationToken(
				new TestPrincipal(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

		mockMvc.perform(post("/api/works/{workId}/upload-complete", workId)
					.with(authentication(actor))
					.with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(workId)))
				.andExpect(jsonPath("$.data.status").value("ACTIVE"))
				.andExpect(jsonPath("$.data.width").value(1024))
				.andExpect(jsonPath("$.data.height").value(1200));

		entityManager.flush();

		String status = jdbcClient.sql("SELECT status FROM artworks WHERE id = :workId")
				.param("workId", workId)
				.query(String.class)
				.single();
		org.assertj.core.api.Assertions.assertThat(status).isEqualTo("ACTIVE");

		// 모델이 돈 것이 아니라 운영자가 끈 것임이 잡에 남아야 한다.
		// 이게 없으면 나중에 「검사를 통과한 작품」과 구별할 수 없다.
		Map<String, Object> job = jdbcClient.sql("""
				SELECT status, tagging_status, moderation_status, moderation_decision,
				       tagger_model, moderator_model
				FROM ai_analysis_jobs
				WHERE artwork_id = :workId
				""")
				.param("workId", workId)
				.query()
				.singleRow();
		org.assertj.core.api.Assertions.assertThat(job)
				.containsEntry("status", "SUCCEEDED")
				.containsEntry("tagging_status", "ok")
				.containsEntry("moderation_status", "ok")
				.containsEntry("moderation_decision", "allow")
				.containsEntry("tagger_model", "disabled")
				.containsEntry("moderator_model", "disabled");
	}

	/**
	 * 업로드 1단계에서 고른 대표 화풍이 AI 를 끈 채로도 남아 있어야 한다.
	 *
	 * AI 는 태그를 처음 채우는 쪽이 아니라 **덮어쓰는** 쪽이다. 그래서 꺼도 갤러리와
	 * 등록 화면이 빈 칸이 되지 않는다 — 이 테스트가 그 전제를 지킨다.
	 */
	@Test
	void keepsTheStyleTheUploaderDeclaredWhenAiAnalysisIsDisabled() throws Exception {
		long userId = jdbcClient.sql("INSERT INTO users (nickname) VALUES ('declared-u') RETURNING id")
				.query(Long.class)
				.single();
		long styleTagId = jdbcClient.sql("SELECT id FROM tags WHERE code = 'style-1'")
				.query(Long.class)
				.single();
		// ArtworkImageInspector.MINIMUM_SIDE 가 1024 다. 그보다 작으면 규격에서 걸린다.
		byte[] image = png(1024, 1024);
		when(objectStorage.preparePut(anyString(), eq("image/png"), any()))
				.thenReturn(new ArtworkObjectStorage.UploadTarget(
						"http://localhost:9000/aicc-artworks/presigned",
						OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(15),
						Map.of("Content-Type", "image/png")));
		when(objectStorage.read(anyString(), anyLong()))
				.thenReturn(new ArtworkObjectStorage.StoredObject(image, "image/png", image.length));
		var actor = new UsernamePasswordAuthenticationToken(
				new TestPrincipal(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

		String created = mockMvc.perform(post("/api/works")
					.with(authentication(actor))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("""
							{
							  "title": "선언한 화풍",
							  "prompt": "a cat",
							  "model": "sdxl",
							  "promptVisibility": "PUBLIC",
							  "primaryStyleId": "%d",
							  "file": {"filename": "image.png", "contentType": "image/png", "sizeBytes": %d}
							}
							""".formatted(styleTagId, image.length)))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
		long workId = Long.parseLong(created.replaceAll(".*\"workId\"\\s*:\\s*\"(\\d+)\".*", "$1"));

		mockMvc.perform(post("/api/works/{workId}/upload-complete", workId)
					.with(authentication(actor))
					.with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("ACTIVE"));

		entityManager.flush();

		Map<String, Object> primary = jdbcClient.sql("""
				SELECT tag_id, source FROM artwork_tags
				WHERE artwork_id = :workId AND primary_style = true
				""")
				.param("workId", workId)
				.query()
				.singleRow();
		org.assertj.core.api.Assertions.assertThat(primary)
				.containsEntry("tag_id", styleTagId)
				.containsEntry("source", "USER");
	}

	private byte[] png(int width, int height) throws Exception {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(image, "png", output);
		return output.toByteArray();
	}

	public record TestPrincipal(Long userId) implements com.ssafy.aicc.common.security.AuthenticatedPrincipal {
	}
}
