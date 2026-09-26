package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ssafy.aicc.studio.application.GeneratedArtworkPort;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort.StoredArtwork;
import com.ssafy.aicc.studio.application.GeneratedObjectMissingException;
import com.ssafy.aicc.studio.application.GpuJobResult;
import com.ssafy.aicc.studio.application.StudioJobReaper;
import com.ssafy.aicc.studio.application.StudioResultRetryWorker;
import com.ssafy.aicc.studio.application.StudioResultService;

/**
 * 결과 소비 → `artworks` 연결 → 잡 종료(설계 문서 3절 「결과 처리 트랜잭션」).
 *
 * <p>MinIO 읽기는 포트를 mock으로 둔다. 여기서 지키는 것은 <b>잡 상태 전이와 멱등성</b>이다.
 */
@Import(TestcontainersConfiguration.class)
// 리퍼는 app/src/test/resources/application.properties 에서 전역으로 꺼져 있다.
// 여기 properties 로 또 쓰면 값은 같은데 컨텍스트 캐시 키만 갈라져 기동이 한 번 더 든다.
@SpringBootTest
class StudioResultIntegrationTests {

	@Autowired
	private StudioResultService resultService;

	@Autowired
	private StudioResultRetryWorker retryWorker;

	@Autowired
	private StudioJobReaper reaper;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private GeneratedArtworkPort artworkPort;

	private long userId;
	private UUID jobId;

	@BeforeEach
	void seed() {
		// 닉네임은 2~12자다(ck_users_nickname_length).
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "rs-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		jobId = insertQueuedJob();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void linksTheArtworkAndFinishesTheJob() {
		long artworkId = insertArtwork("aaaa");
		when(artworkPort.store(any())).thenReturn(new StoredArtwork(artworkId, false));

		resultService.apply(success(1344, 768, 42L, 8612));

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("SUCCEEDED");
		assertThat(job.get("artwork_id")).isEqualTo(artworkId);
		assertThat(job.get("width")).isEqualTo(1344);
		assertThat(job.get("height")).isEqualTo(768);
		assertThat(job.get("seed")).isEqualTo(42L);
		assertThat(job.get("elapsed_ms")).isEqualTo(8612);
		assertThat(job.get("completed_at")).isNotNull();
	}

	/**
	 * 홀드는 성공 경로에서 건드리지 않는다. settle 이 올 때까지 잡힌 채로 둔다 — 소각 서명이
	 * 아직 없기 때문이다(설계 문서 3절 5번).
	 */
	@Test
	void keepsTheHoldAfterSuccess() {
		when(artworkPort.store(any())).thenReturn(new StoredArtwork(insertArtwork("bbbb"), false));

		resultService.apply(success(1024, 1024, 1L, 8600));

		assertThat(job().get("settled_at")).isNull();
		assertThat(job().get("hold_amount")).isEqualTo(3);
	}

	/** 같은 결과가 두 번 와도 한 번만 반영한다. ack 유실·브로커 재시작에 대한 방어다. */
	@Test
	void appliesTheSameResultOnlyOnce() {
		long artworkId = insertArtwork("cccc");
		when(artworkPort.store(any())).thenReturn(new StoredArtwork(artworkId, false));

		GpuJobResult result = success(1024, 1024, 7L, 8000);
		resultService.apply(result);
		// singleRow() 는 timestamptz 를 java.sql.Timestamp 로 준다.
		Timestamp firstCompletion = (Timestamp) job().get("completed_at");
		resultService.apply(result);

		assertThat(job().get("completed_at")).isEqualTo(firstCompletion);
		// 이미 끝난 잡은 객체를 다시 읽지도 않는다. 1.3MB 를 또 내려받을 이유가 없다.
		verify(artworkPort, times(1)).store(any());
	}

	/** 실패 회신은 잡을 내리고 홀드를 푼다. */
	@Test
	void failsTheJobAndReleasesTheHold() {
		resultService.apply(new GpuJobResult(
				jobId, false, "SD_UNAVAILABLE", "생성 서버가 안 떴습니다", null, null, null, null, 3));

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("FAILED");
		assertThat(job.get("error_code")).isEqualTo("SD_UNAVAILABLE");
		assertThat(job.get("completed_at")).isNotNull();
		assertThat(activeHold()).isZero();
	}

	/** 워커가 성공이라 해도 객체 존재는 Spring 이 확인한다(설계 문서 3절 2번). */
	@Test
	void failsWhenTheObjectIsNotThere() {
		doThrow(new GeneratedObjectMissingException("works/1/x.png", null))
				.when(artworkPort).store(any());

		resultService.apply(success(1024, 1024, 1L, 8000));

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("FAILED");
		assertThat(job.get("error_code")).isEqualTo("STORAGE_MISSING");
		assertThat(activeHold()).isZero();
	}

	/** 같은 seed·프롬프트로 다시 만들면 바이트가 같다. 기존 작품을 가리키고 성공으로 끝낸다. */
	@Test
	void reusesAnArtworkThatAlreadyHasTheSameBytes() {
		long artworkId = insertArtwork("dddd");
		when(artworkPort.store(any())).thenReturn(new StoredArtwork(artworkId, true));

		resultService.apply(success(1024, 1024, 5L, 8000));

		assertThat(job().get("status")).isEqualTo("SUCCEEDED");
		assertThat(job().get("artwork_id")).isEqualTo(artworkId);
	}

	/** 리퍼가 이미 내린 잡에 결과가 늦게 와도 되살리지 않는다. */
	@Test
	void leavesAJobTheReaperAlreadyExpired() {
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'EXPIRED', error_code = 'GEN_TIMEOUT',"
						+ " completed_at = CURRENT_TIMESTAMP WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString()).update();
		when(artworkPort.store(any())).thenReturn(new StoredArtwork(insertArtwork("eeee"), false));

		resultService.apply(success(1024, 1024, 1L, 8000));

		assertThat(job().get("status")).isEqualTo("EXPIRED");
	}

	/**
	 * 작품 등록이 실패해도 결과를 잃지 않는다(MSA 5단계). 잡은 RESULT_RECEIVED 로 남아 토큰을 잡고 있고, 다음 시도
	 * 시각이 15초 뒤로 잡힌다.
	 */
	@Test
	void keepsTheResultWhenArtworkRegistrationFails() {
		doThrow(new IllegalStateException("artwork-service 503")).when(artworkPort).store(any());

		resultService.apply(success(1344, 768, 42L, 8612));

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("RESULT_RECEIVED");
		assertThat(job.get("result_attempts")).isEqualTo(1);
		assertThat(job.get("result_last_error")).isEqualTo("artwork-service 503");
		assertThat(((Timestamp) job.get("result_next_attempt_at")).toInstant())
				.isAfter(Instant.now().plusSeconds(10));
		assertThat(job.get("width")).isEqualTo(1344);
		assertThat(job.get("completed_at")).isNull();
		assertThat(heldAmount()).isEqualTo(3);
	}

	/** Artwork 가 돌아오면 재시도 worker 가 같은 객체 키로 다시 불러 성공으로 닫는다 */
	@Test
	void retriesTheRegistrationWithTheSameKeyUntilItSucceeds() {
		long artworkId = insertArtwork("ffff");
		when(artworkPort.store(any()))
				.thenThrow(new IllegalStateException("artwork-service 503"))
				.thenReturn(new StoredArtwork(artworkId, false));
		resultService.apply(success(1024, 1024, 3L, 8000));
		makeRetryDue();

		assertThat(retryWorker.retryDue()).isEqualTo(1);

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("SUCCEEDED");
		assertThat(job.get("artwork_id")).isEqualTo(artworkId);
		assertThat(job.get("seed")).isEqualTo(3L);
		assertThat(job.get("result_next_attempt_at")).isNull();
		org.mockito.ArgumentCaptor<GeneratedArtworkPort.StoreGeneratedArtwork> commands =
				org.mockito.ArgumentCaptor.forClass(GeneratedArtworkPort.StoreGeneratedArtwork.class);
		verify(artworkPort, times(2)).store(commands.capture());
		assertThat(commands.getAllValues()).extracting(GeneratedArtworkPort.StoreGeneratedArtwork::objectKey)
				.containsOnly("works/" + userId + "/" + jobId + ".png");
	}

	/** 한도까지 불러도 안 되면 실패로 닫아 홀드를 푼다 */
	@Test
	void givesUpAfterTheLastAttempt() {
		doThrow(new IllegalStateException("artwork-service 503")).when(artworkPort).store(any());
		resultService.apply(success(1024, 1024, 3L, 8000));
		jdbc.sql("UPDATE studio_generate_jobs SET result_attempts = 11 WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString()).update();
		makeRetryDue();

		retryWorker.retryDue();

		Map<String, Object> job = job();
		assertThat(job.get("status")).isEqualTo("FAILED");
		assertThat(job.get("error_code")).isEqualTo("ARTWORK_REGISTRATION_FAILED");
		assertThat(job.get("result_attempts")).isEqualTo(12);
		assertThat(heldAmount()).isZero();
	}

	/** 결과를 받은 잡은 데드라인이 지나도 리퍼가 내리지 않는다 — 그림은 이미 있고 등록만 남았다 */
	@Test
	void theReaperLeavesAReceivedResult() {
		doThrow(new IllegalStateException("artwork-service 503")).when(artworkPort).store(any());
		resultService.apply(success(1024, 1024, 3L, 8000));
		jdbc.sql("UPDATE studio_generate_jobs SET deadline_at = CURRENT_TIMESTAMP - interval '1 minute'"
						+ " WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString()).update();

		reaper.reap();

		assertThat(job().get("status")).isEqualTo("RESULT_RECEIVED");
	}

	/** 결과가 다시 와도 받아 둔 잡의 등록을 겹쳐 부르지 않는다. 이어 가는 것은 재시도 worker 다 */
	@Test
	void aRedeliveredResultDoesNotRegisterAgain() {
		doThrow(new IllegalStateException("artwork-service 503")).when(artworkPort).store(any());
		GpuJobResult result = success(1024, 1024, 3L, 8000);

		resultService.apply(result);
		resultService.apply(result);

		verify(artworkPort, times(1)).store(any());
		assertThat(job().get("result_attempts")).isEqualTo(1);
	}

	/** 두 worker 가 같이 돌아도 한 잡은 한 곳만 부른다 — 집은 쪽이 다음 시도 시각을 미루고 커밋한 뒤 부른다 */
	@Test
	void twoWorkersDoNotRegisterTheSameJobTogether() throws Exception {
		long artworkId = insertArtwork("abab");
		CountDownLatch calling = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(artworkPort.store(any()))
				.thenThrow(new IllegalStateException("artwork-service 503"))
				.thenAnswer(invocation -> {
					calling.countDown();
					release.await(10, TimeUnit.SECONDS);
					return new StoredArtwork(artworkId, false);
				});
		resultService.apply(success(1024, 1024, 3L, 8000));
		makeRetryDue();

		CompletableFuture<Integer> first = CompletableFuture.supplyAsync(retryWorker::retryDue);
		assertThat(calling.await(10, TimeUnit.SECONDS)).isTrue();
		int second = retryWorker.retryDue();
		release.countDown();

		assertThat(second).isZero();
		assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(1);
		assertThat(job().get("status")).isEqualTo("SUCCEEDED");
		verify(artworkPort, times(2)).store(any());
	}

	/** 우리가 보낸 적 없는 jobId. 남의 큐를 읽고 있거나 배포가 어긋난 상황이다. */
	@Test
	void ignoresAResultForAnUnknownJob() {
		resultService.apply(new GpuJobResult(
				UUID.randomUUID(), true, null, null, "works/9/x.png", 1024, 1024, 1L, 100));

		assertThat(job().get("status")).isEqualTo("QUEUED");
	}

	private GpuJobResult success(int width, int height, long seed, int elapsedMs) {
		return new GpuJobResult(jobId, true, null, null,
				"works/" + userId + "/" + jobId + ".png", width, height, seed, elapsedMs);
	}

	private UUID insertQueuedJob() {
		UUID requestId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, created_at)"
						+ " VALUES (CAST(:requestId AS uuid), :userId, 'sdxl-base', 'a cat', '', '1:1', 1024,"
						+ " :outputKey, 'QUEUED', 3, :deadlineAt, :createdAt)")
				.param("requestId", requestId.toString())
				.param("userId", userId)
				.param("outputKey", "works/" + userId + "/" + requestId + ".png")
				.param("deadlineAt", OffsetDateTime.ofInstant(now.plusSeconds(90), ZoneOffset.UTC))
				.param("createdAt", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
				.update();
		return requestId;
	}

	private long insertArtwork(String hashPrefix) {
		return jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, image_object_key,"
						+ " image_content_type, image_size_bytes, image_width, image_height, image_sha256_hash,"
						+ " upload_expires_at, upload_completed_at) VALUES (:creatorId, 'a cat', 'ACTIVE',"
						+ " 'GENERATED', :objectKey, 'image/png', 1000, 1024, 1024, :hash,"
						+ " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("creatorId", userId)
				.param("objectKey", "works/" + userId + "/" + hashPrefix + ".png")
				.param("hash", hashPrefix.repeat(16))
				.query(Long.class).single();
	}

	private Map<String, Object> job() {
		return jdbc.sql("SELECT * FROM studio_generate_jobs WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString())
				.query()
				.singleRow();
	}

	private void makeRetryDue() {
		jdbc.sql("UPDATE studio_generate_jobs SET result_next_attempt_at = CURRENT_TIMESTAMP - interval '1 second'"
						+ " WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString()).update();
	}

	/** 가용 잔액 계산이 빼는 금액(StudioGenerateJobRepository.sumActiveHolds) */
	private long heldAmount() {
		return jdbc.sql("SELECT coalesce(sum(hold_amount), 0) FROM studio_generate_jobs"
						+ " WHERE user_id = :id AND status IN ('QUEUED', 'RUNNING', 'RESULT_RECEIVED')"
						+ " AND settled_at IS NULL")
				.param("id", userId)
				.query(Long.class).single();
	}

	/** 아직 잡혀 있는 금액. 실패·만료면 0이어야 한다. */
	private long activeHold() {
		return jdbc.sql("SELECT coalesce(sum(hold_amount), 0) FROM studio_generate_jobs"
						+ " WHERE user_id = :id AND status IN ('QUEUED', 'RUNNING', 'SUCCEEDED')"
						+ " AND settled_at IS NULL")
				.param("id", userId)
				.query(Long.class).single();
	}
}
