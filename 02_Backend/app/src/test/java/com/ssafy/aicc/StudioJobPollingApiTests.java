package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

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

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * `GET /api/studio/jobs/{jobId}`(설계 문서 1절 ②·7절).
 *
 * <p>프론트 `GenerateJobSchema` 는 `status` 로 갈라지는 discriminated union 이다.
 * <b>해당 상태의 필드만 나가야 한다</b> — 남는 키가 null로 섞여도 zod 파싱이 깨진다.
 */
@Import(TestcontainersConfiguration.class)
// 리퍼는 app/src/test/resources/application.properties 에서 전역으로 꺼져 있다.
// 여기 properties 로 또 쓰면 값은 같은데 컨텍스트 캐시 키만 갈라져 기동이 한 번 더 든다.
@SpringBootTest
@AutoConfigureMockMvc
class StudioJobPollingApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;
	private long otherUserId;

	@BeforeEach
	void seed() {
		userId = insertUser("po");
		otherUserId = insertUser("pt");
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
	}

	/**
	 * 0에서 시작하지 않고 95를 넘지 않는다. 0% 막대는 고장으로 읽히고, 100%인데 안 끝난 화면이
	 * 제일 나쁘다(설계 문서 7절).
	 */
	@Test
	void reportsRunningWithASynthesizedProgress() throws Exception {
		UUID jobId = insertJob(userId, "QUEUED", Instant.now());

		mockMvc.perform(poll(jobId, userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("running"))
				.andExpect(jsonPath("$.data.progress").value(5))
				.andExpect(jsonPath("$.data.etaSec").isNumber())
				// running 에는 결과 필드가 섞이지 않는다.
				.andExpect(jsonPath("$.data.workId").doesNotExist())
				.andExpect(jsonPath("$.data.mediumUrl").doesNotExist())
				.andExpect(jsonPath("$.data.code").doesNotExist())
				.andExpect(jsonPath("$.data.refunded").doesNotExist());
	}

	/** progress 는 0~100 정수다. 화면이 width 백분율로 그대로 쓴다. */
	@Test
	void growsProgressAsTimePassesButStopsAt95() throws Exception {
		UUID jobId = insertJob(userId, "QUEUED", Instant.now().minusSeconds(4));

		mockMvc.perform(poll(jobId, userId))
				// 8.9초 추정에 4초 경과면 5 + 90*4/8.9 = 45 근처다. 범위를 넓게 잡으면
				// 계수를 90에서 9로 줄여도 통과해 버린다.
				.andExpect(jsonPath("$.data.progress").value(
						org.hamcrest.Matchers.both(org.hamcrest.Matchers.greaterThan(35))
								.and(org.hamcrest.Matchers.lessThan(60))));

		// 추정을 한참 넘긴 잡. 막대는 95에 멈추고 etaSec 은 사라진다.
		UUID stale = insertJob(userId, "QUEUED", Instant.now().minusSeconds(80));
		mockMvc.perform(poll(stale, userId))
				.andExpect(jsonPath("$.data.progress").value(95))
				// 키는 남고 값만 null 이다. 프론트 계약이 z.number().nullable() 이라
				// 키가 사라지면 zod 가 Required 로 실패하고 화면에 「약 undefined초」가 뜬다.
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("etaSec")))
				.andExpect(jsonPath("$.data.etaSec").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void reportsDoneWithTheImageAddress() throws Exception {
		UUID jobId = insertJob(userId, "QUEUED", Instant.now());
		long artworkId = insertArtwork(userId, objectKey(jobId));
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'SUCCEEDED', artwork_id = :artworkId,"
						+ " width = 1344, height = 768, completed_at = CURRENT_TIMESTAMP"
						+ " WHERE request_id = CAST(:jobId AS uuid)")
				.param("artworkId", artworkId).param("jobId", jobId.toString()).update();

		mockMvc.perform(poll(jobId, userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("done"))
				.andExpect(jsonPath("$.data.workId").value(String.valueOf(artworkId)))
				.andExpect(jsonPath("$.data.mediumUrl", startsWith("http")))
				// 16:9 는 정사각형이 아니다. 화면이 캔버스 비율을 이 값으로 잡는다.
				.andExpect(jsonPath("$.data.width").value(1344))
				.andExpect(jsonPath("$.data.height").value(768))
				.andExpect(jsonPath("$.data.progress").doesNotExist());
	}

	/** 스튜디오 URL은 갤러리(기본 10분)보다 길다. 화면이 결과를 들고 있고 갱신 경로가 없다. */
	@Test
	void signsTheImageAddressForLongerThanTheGallery() throws Exception {
		UUID jobId = insertJob(userId, "QUEUED", Instant.now());
		long artworkId = insertArtwork(userId, objectKey(jobId));
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'SUCCEEDED', artwork_id = :artworkId,"
						+ " width = 1024, height = 1024, completed_at = CURRENT_TIMESTAMP"
						+ " WHERE request_id = CAST(:jobId AS uuid)")
				.param("artworkId", artworkId).param("jobId", jobId.toString()).update();

		String body = mockMvc.perform(poll(jobId, userId))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		// presigned URL 의 X-Amz-Expires 는 초 단위다. 3600 이면 60분이다.
		assertThat(body).contains("X-Amz-Expires=3600");
	}

	/** 화면은 code 를 읽지 않고 refunded 만 본다. 그래도 운영·로그용으로 채운다. */
	@Test
	void reportsFailedWithTheRefundFlag() throws Exception {
		UUID jobId = insertJob(userId, "QUEUED", Instant.now());
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'FAILED', error_code = 'SD_UNAVAILABLE',"
						+ " completed_at = CURRENT_TIMESTAMP WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString()).update();

		mockMvc.perform(poll(jobId, userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("failed"))
				.andExpect(jsonPath("$.data.code").value("SD_UNAVAILABLE"))
				.andExpect(jsonPath("$.data.refunded").value(true))
				.andExpect(jsonPath("$.data.workId").doesNotExist());
	}

	/** 리퍼가 내린 잡도 화면에는 실패다. 홀드는 풀려 있다. */
	@Test
	void reportsExpiredAsFailed() throws Exception {
		UUID jobId = insertJob(userId, "QUEUED", Instant.now());
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'EXPIRED', error_code = 'GEN_TIMEOUT',"
						+ " completed_at = CURRENT_TIMESTAMP WHERE request_id = CAST(:jobId AS uuid)")
				.param("jobId", jobId.toString()).update();

		mockMvc.perform(poll(jobId, userId))
				.andExpect(jsonPath("$.data.status").value("failed"))
				.andExpect(jsonPath("$.data.code").value("GEN_TIMEOUT"))
				.andExpect(jsonPath("$.data.refunded").value(true));
	}

	/** 403을 주면 그 jobId가 존재한다는 사실이 새어 나간다(설계 문서 8절). */
	@Test
	void hidesSomeoneElsesJobBehindTheSame404() throws Exception {
		UUID mine = insertJob(userId, "QUEUED", Instant.now());
		UUID theirs = insertJob(otherUserId, "QUEUED", Instant.now());

		mockMvc.perform(poll(mine, otherUserId))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(poll(theirs, userId))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		// 없는 잡도 같은 응답이라 존재 여부를 가릴 수 없다.
		mockMvc.perform(poll(UUID.randomUUID(), userId))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	/** UUID가 아니면 존재할 수 없는 jobId다. 500이 아니라 404여야 한다. */
	@Test
	void answers404ForAnIdThatIsNotAUuid() throws Exception {
		mockMvc.perform(get("/api/studio/jobs/not-a-uuid").with(authentication(actor(userId))))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/studio/jobs/" + UUID.randomUUID()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder poll(
			UUID jobId, long actorId) {
		return get("/api/studio/jobs/" + jobId).with(authentication(actor(actorId)));
	}

	private static String objectKey(UUID jobId) {
		return "works/studio-test/" + jobId + ".png";
	}

	private UUID insertJob(long ownerId, String status, Instant createdAt) {
		UUID requestId = UUID.randomUUID();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, created_at)"
						+ " VALUES (CAST(:requestId AS uuid), :userId, 'sdxl-base', 'a cat', '', '1:1', 1024,"
						+ " :outputKey, :status, 3, :deadlineAt, :createdAt)")
				.param("requestId", requestId.toString())
				.param("userId", ownerId)
				.param("outputKey", objectKey(requestId))
				.param("status", status)
				.param("deadlineAt", OffsetDateTime.ofInstant(createdAt.plusSeconds(90), ZoneOffset.UTC))
				.param("createdAt", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC))
				.update();
		return requestId;
	}

	private long insertArtwork(long creatorId, String objectKey) {
		return jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, image_object_key,"
						+ " image_content_type, image_size_bytes, image_width, image_height, image_sha256_hash,"
						+ " upload_expires_at, upload_completed_at) VALUES (:creatorId, 'a cat', 'ACTIVE',"
						+ " 'GENERATED', :objectKey, 'image/png', 1000, 1344, 768, :hash,"
						+ " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("creatorId", creatorId)
				.param("objectKey", objectKey)
				.param("hash", String.format("%064x", objectKey.hashCode() & 0xffffffffL))
				.query(Long.class).single();
	}

	/** 닉네임은 2~12자다(ck_users_nickname_length). 접두어 2자 + 꼬리 8자면 11자다. */
	private long insertUser(String prefix) {
		return jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", prefix + "-" + UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		AuthenticatedPrincipal principal = () -> id;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
