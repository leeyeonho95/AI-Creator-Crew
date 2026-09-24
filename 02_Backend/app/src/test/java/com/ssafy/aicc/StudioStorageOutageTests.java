package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.storage.ArtworkObjectStorage;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.application.StudioResultRetryWorker;
import com.ssafy.aicc.studio.application.StudioResultService;
import com.ssafy.aicc.studio.application.GpuJobResult;

/**
 * 생성 결과 → 작품 등록을 실제 등록 경로(Artwork {@code GeneratedArtworkRegistration})로 태운다. MinIO 포트만 흉내 낸다.
 * MinIO 일시 장애는 잡을 {@code STORAGE_MISSING} 으로 닫지 않고 결과를 쥔 채 기다리다가, MinIO 가 돌아오면 같은 객체 키로
 * 등록한다. 객체가 실제로 없을 때만 {@code STORAGE_MISSING} 이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StudioStorageOutageTests {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private StudioResultService resultService;

	@Autowired
	private StudioResultRetryWorker retryWorker;

	@MockitoBean
	private ArtworkObjectStorage objectStorage;

	private long userId;
	private UUID jobId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "so-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		jobId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, created_at)"
						+ " VALUES (CAST(:requestId AS uuid), :userId, 'sdxl-base', 'a cat', '', '1:1', 1024,"
						+ " :outputKey, 'QUEUED', 3, :deadlineAt, :createdAt)")
				.param("requestId", jobId.toString()).param("userId", userId).param("outputKey", objectKey())
				.param("deadlineAt", OffsetDateTime.ofInstant(now.plusSeconds(90), ZoneOffset.UTC))
				.param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.update();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM ai_analysis_jobs WHERE artwork_id IN (SELECT id FROM artworks WHERE creator_id = :id)")
				.param("id", userId).update();
		jdbc.sql("DELETE FROM artwork_generation_metadata WHERE artwork_id IN"
				+ " (SELECT id FROM artworks WHERE creator_id = :id)").param("id", userId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void waitsOutAMinioOutageAndRegistersOnceItIsBack() throws Exception {
		byte[] bytes = png();
		when(objectStorage.read(eq(objectKey()), anyLong()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE))
				.thenReturn(new ArtworkObjectStorage.StoredObject(bytes, "image/png", bytes.length));

		resultService.apply(success());
		Map<String, Object> waiting = job();
		assertThat(waiting.get("status")).isEqualTo("RESULT_RECEIVED");
		assertThat(waiting.get("error_code")).isNull();

		jdbc.sql("UPDATE studio_generate_jobs SET result_next_attempt_at = CURRENT_TIMESTAMP - interval '1 second'"
				+ " WHERE request_id = CAST(:id AS uuid)").param("id", jobId.toString()).update();
		assertThat(retryWorker.retryDue()).isEqualTo(1);

		Map<String, Object> done = job();
		assertThat(done.get("status")).isEqualTo("SUCCEEDED");
		assertThat(jdbc.sql("SELECT count(*) FROM artworks WHERE image_object_key = :key").param("key", objectKey())
				.query(Long.class).single()).isOne();
	}

	@Test
	void closesAsStorageMissingOnlyWhenTheObjectIsReallyGone() {
		when(objectStorage.read(eq(objectKey()), anyLong()))
				.thenThrow(new BusinessException(ArtworkErrorCode.UPLOAD_OBJECT_NOT_FOUND));

		resultService.apply(success());

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("FAILED");
		assertThat(job.get("error_code")).isEqualTo("STORAGE_MISSING");
	}

	private String objectKey() {
		return "works/" + userId + "/" + jobId + ".png";
	}

	private GpuJobResult success() {
		return new GpuJobResult(jobId, true, null, null, objectKey(), 64, 48, 7L, 1000);
	}

	private Map<String, Object> job() {
		return jdbc.sql("SELECT * FROM studio_generate_jobs WHERE request_id = CAST(:id AS uuid)")
				.param("id", jobId.toString()).query().singleRow();
	}

	private byte[] png() throws Exception {
		BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
		image.setRGB(3, 3, (int) (System.nanoTime() & 0xFFFFFF));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(image, "png", out);
		return out.toByteArray();
	}
}
