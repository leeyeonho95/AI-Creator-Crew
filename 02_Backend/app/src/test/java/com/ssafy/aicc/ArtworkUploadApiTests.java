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

	@Test
	void verifiesStoredImageAndActivatesOwnedWork() throws Exception {
		long userId = jdbcClient.sql("INSERT INTO users (nickname) VALUES ('complete-u') RETURNING id")
				.query(Long.class)
				.single();
		byte[] image = png(1024, 1200);
		String objectKey = "works/complete-user/image.png";
		long workId = jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id, title, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, upload_expires_at
				)
				VALUES (:creatorId, '완료 작품', :objectKey, 'image.png', 'image/png', :size,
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

		String status = jdbcClient.sql("SELECT status FROM artworks WHERE id = :workId")
				.param("workId", workId)
				.query(String.class)
				.single();
		org.assertj.core.api.Assertions.assertThat(status).isEqualTo("ACTIVE");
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
