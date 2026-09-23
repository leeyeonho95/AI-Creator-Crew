package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;

/**
 * AI 분석을 <b>켠</b> 흐름. 끈 흐름은 {@link ArtworkUploadApiTests} 가 본다.
 *
 * <p>두 경로가 갈라지는 자리는 {@code ArtworkUploadCompletionTransaction} 한 곳이고,
 * 거기서 {@code aicc.ai.enabled} 를 읽는다. 켠 쪽은 <b>여기서 끝내지 않는다</b> —
 * 잡을 QUEUED 로 두고 워커가 FastAPI {@code /analyze} 를 거쳐 판정에 따라
 * ACTIVE·REVIEW_NEEDED·REJECTED 로 옮긴다(api-specification.md 4.3).
 *
 * <p>{@code internal-key} 를 같이 주는 이유는 {@code AiAnalysisClientConfiguration} 이
 * 비어 있으면 컨텍스트를 못 띄우게 막아 두었기 때문이다. 워커는 initial-delay 가 90초라
 * 테스트 동안 돌지 않으므로 실제 ML 호출은 일어나지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.ai.enabled=true",
		"aicc.ai.internal-key=test-internal-key",
		"aicc.ai.vocabulary.sync-enabled=false"
})
@AutoConfigureMockMvc
@Transactional
class ArtworkUploadWithAiAnalysisApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbcClient;

	@Autowired
	private jakarta.persistence.EntityManager entityManager;

	@MockitoBean
	private ArtworkObjectStorage objectStorage;

	@Test
	void queuesAnalysisAndWaitsWhenAiAnalysisIsEnabled() throws Exception {
		long userId = jdbcClient.sql("INSERT INTO users (nickname) VALUES ('ai-on-u') RETURNING id")
				.query(Long.class)
				.single();
		byte[] image = png(1024, 1200);
		String objectKey = "works/ai-on-user/image.png";
		long workId = jdbcClient.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, upload_expires_at
				)
				VALUES (:creatorId, '분석 대기 작품', 'UPLOADED', :objectKey, 'image.png', 'image/png', :size,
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
				.andExpect(jsonPath("$.data.status").value("ANALYSIS_PENDING"));

		entityManager.flush();

		String status = jdbcClient.sql("SELECT status FROM artworks WHERE id = :workId")
				.param("workId", workId)
				.query(String.class)
				.single();
		org.assertj.core.api.Assertions.assertThat(status).isEqualTo("ANALYSIS_PENDING");

		String jobStatus = jdbcClient.sql("SELECT status FROM ai_analysis_jobs WHERE artwork_id = :workId")
				.param("workId", workId)
				.query(String.class)
				.single();
		org.assertj.core.api.Assertions.assertThat(jobStatus).isEqualTo("QUEUED");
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
