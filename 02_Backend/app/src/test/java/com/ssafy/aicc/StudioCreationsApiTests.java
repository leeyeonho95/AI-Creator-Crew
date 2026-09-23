package com.ssafy.aicc;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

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

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

/**
 * `GET /api/studio/creations` — 내가 만든 그림 목록.
 *
 * <p>응답이 <b>배열 하나</b>다(`StudioCreationListSchema = z.array(...)`). 다른 목록 API 의
 * 커서 규약을 따르지 않으므로, 봉투가 `{data: [...]}` 인지부터 못박아 둔다.
 *
 * <p>가장 중요한 단정은 <b>작품이 지워진 잡이 섞이지 않는 것</b>이다. `artwork_id` 는
 * `ON DELETE SET NULL` 이라 null 이 될 수 있고, 그 행이 나가면 `workId: z.string()` 이
 * 실패해 <b>목록 전체가</b> 버려진다. 한 점 때문에 나머지를 못 보는 것이 제일 나쁘다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class StudioCreationsApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	/** 서비스와 같은 경계여야 한다. 다르면 자정 근처에서만 깨지는 테스트가 된다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private long userId;
	private long otherUserId;

	@BeforeEach
	void seed() {
		userId = insertUser("cr");
		otherUserId = insertUser("co");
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

	/** 만든 적이 없으면 빈 배열이다. 404 가 아니다 — 화면이 「아직 없다」를 그린다. */
	@Test
	void answersAnEmptyListWhenNothingWasMade() throws Exception {
		mockMvc.perform(list(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").isArray())
				.andExpect(jsonPath("$.data").isEmpty());
	}

	/** 출품 여부는 `artworks.hidden` 의 반대다. 생성 직후에는 숨겨져 있다. */
	@Test
	void marksHiddenArtworksAsNotSubmitted() throws Exception {
		succeeded(userId, "a watercolor cat", true, Instant.now());

		mockMvc.perform(list(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].submitted").value(false))
				.andExpect(jsonPath("$.data[0].prompt").value("a watercolor cat"))
				// 모델 이름은 studio_models 시드에서 온다. id 를 그대로 내보내면 화면에 'sdxl-base' 가 뜬다.
				.andExpect(jsonPath("$.data[0].modelName").value("SDXL 1.0"))
				.andExpect(jsonPath("$.data[0].mediumUrl", startsWith("http")))
				.andExpect(jsonPath("$.data[0].width").value(1344))
				.andExpect(jsonPath("$.data[0].height").value(768))
				.andExpect(jsonPath("$.data[0].workId").isString())
				.andExpect(jsonPath("$.data[0].createdAt").isString());

		// 숨김을 풀면 출품된 것이다.
		// hidden_at 도 같이 비운다. ck_artworks_hidden_at 이 둘의 짝을 강제한다.
		jdbc.sql("UPDATE artworks SET hidden = false, hidden_at = NULL WHERE creator_id = :id")
				.param("id", userId).update();
		mockMvc.perform(list(userId))
				.andExpect(jsonPath("$.data[0].submitted").value(true));
	}

	/** 최근 것이 위다. 스튜디오에서 방금 만든 그림을 찾으려고 스크롤하게 두지 않는다. */
	@Test
	void ordersNewestFirst() throws Exception {
		// 몇 초만 벌린다. 몇 분씩 빼면 자정 직후에 돌 때 「어제」로 넘어가 간헐 실패한다.
		succeeded(userId, "older", true, Instant.now().minusSeconds(2));
		succeeded(userId, "newer", true, Instant.now());

		mockMvc.perform(list(userId))
				.andExpect(jsonPath("$.data.length()").value(2))
				.andExpect(jsonPath("$.data[0].prompt").value("newer"))
				.andExpect(jsonPath("$.data[1].prompt").value("older"));
	}

	/**
	 * <b>작품이 지워진 잡은 빠진다.</b> INNER JOIN 이 그 일을 한다.
	 *
	 * <p>나가면 `workId` 가 null 이 되어 zod 가 목록 전체를 버린다. 그래서 「한 건만 빠진다」가
	 * 아니라 「나머지가 보인다」를 단정한다.
	 */
	@Test
	void leavesOutJobsWhoseArtworkIsGone() throws Exception {
		succeeded(userId, "survivor", true, Instant.now());
		UUID orphan = succeeded(userId, "orphan", true, Instant.now().minusSeconds(2));
		// FK 가 ON DELETE SET NULL 이라 잡은 남고 artwork_id 만 비워진다.
		jdbc.sql("DELETE FROM artworks WHERE id = ("
						+ " SELECT artwork_id FROM studio_generate_jobs WHERE request_id = CAST(:id AS uuid))")
				.param("id", orphan.toString()).update();

		mockMvc.perform(list(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].prompt").value("survivor"))
				// null 이 섞이면 화면이 목록 전체를 버린다. 키 자체가 없어야 한다.
				.andExpect(jsonPath("$.data[*].workId").value(Matchers.everyItem(Matchers.notNullValue())));
	}

	/** 끝나지 않았거나 실패한 잡에는 보여 줄 그림이 없다. */
	@Test
	void leavesOutJobsThatDidNotSucceed() throws Exception {
		succeeded(userId, "done", true, Instant.now());
		insertJob(userId, "QUEUED", "queued", Instant.now());
		UUID failed = insertJob(userId, "QUEUED", "failed", Instant.now());
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'FAILED', error_code = 'SD_ERROR',"
						+ " completed_at = CURRENT_TIMESTAMP WHERE request_id = CAST(:id AS uuid)")
				.param("id", failed.toString()).update();

		mockMvc.perform(list(userId))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].prompt").value("done"));
	}

	/** 철회한 작품은 목록에서 눌러도 열리지 않는다. 미리 뺀다. */
	@Test
	void leavesOutWithdrawnArtworks() throws Exception {
		succeeded(userId, "withdrawn", true, Instant.now());
		jdbc.sql("UPDATE artworks SET status = 'WITHDRAWN' WHERE creator_id = :id")
				.param("id", userId).update();

		mockMvc.perform(list(userId))
				.andExpect(jsonPath("$.data").isEmpty());
	}

	/**
	 * <b>분석이 아직 안 끝난 그림도 나온다.</b> 이 시험이 이 변경의 핵심이다.
	 *
	 * <p>생성된 작품은 {@code ANALYSIS_PENDING} 으로 만들어지고 AI 분석이 끝나야
	 * {@code ACTIVE} 가 된다. 그 사이가 수십 초인데, 화면은 그림이 나오자마자
	 * 「올리기」를 눌러 {@code /upload?work=N} 으로 가서 이 목록에서 그 작품을 찾는다.
	 *
	 * <p>전에는 {@code ACTIVE} 만 봐서 방금 만든 그림이 목록에서 빠졌고, 화면이
	 * 「스튜디오에서 넘어온 그림을 찾지 못했습니다」를 띄우며 <b>파일 올리기로 떨어뜨렸다.</b>
	 * 2026-09-23 작품 589 가 실제로 그렇게 막혔다 — 생성 10:27:53, 조회 10:28:04,
	 * {@code ACTIVE} 10:28:19.
	 */
	@Test
	void includesArtworksWhoseAnalysisHasNotFinished() throws Exception {
		succeeded(userId, "분석 중", true, Instant.now());
		jdbc.sql("UPDATE artworks SET status = 'ANALYSIS_PENDING' WHERE creator_id = :id")
				.param("id", userId).update();

		mockMvc.perform(list(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].prompt").value("분석 중"));
	}

	/**
	 * 유해 판정으로 내려간 것은 그대로 뺀다.
	 *
	 * <p>분석 전을 열어 준다고 <b>분석 결과가 나쁜 것까지</b> 열어 주는 것은 아니다.
	 */
	@Test
	void stillLeavesOutArtworksThatFailedModeration() throws Exception {
		succeeded(userId, "반려", true, Instant.now());
		jdbc.sql("UPDATE artworks SET status = 'REJECTED' WHERE creator_id = :id")
				.param("id", userId).update();

		mockMvc.perform(list(userId))
				.andExpect(jsonPath("$.data").isEmpty());
	}

	/**
	 * <b>오늘(KST) 만든 것만</b> 나온다. 화면이 「오늘 만든 것」으로 쓰고 명세도 같은 말을 한다.
	 *
	 * <p>경계는 서비스와 같은 KST 자정이다. UTC 로 재면 한국 시각 오전 9시 이전에 만든 것이
	 * 전부 「어제」가 되어 오전에만 목록이 비는 고장이 된다.
	 */
	@Test
	void leavesOutWhatWasMadeYesterday() throws Exception {
		Instant todayStart = LocalDate.now(KST).atStartOfDay(KST).toInstant();
		succeeded(userId, "today", true, todayStart.plusSeconds(1));
		succeeded(userId, "yesterday", true, todayStart.minusSeconds(1));

		mockMvc.perform(list(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].prompt").value("today"));
	}

	/** 남의 생성물이 섞이면 프롬프트가 통째로 새어 나간다. */
	@Test
	void neverMixesInSomeoneElsesCreations() throws Exception {
		succeeded(userId, "mine", true, Instant.now());
		succeeded(otherUserId, "theirs", true, Instant.now());

		mockMvc.perform(list(userId))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].prompt").value("mine"));
		mockMvc.perform(list(otherUserId))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].prompt").value("theirs"));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/studio/creations"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	private MockHttpServletRequestBuilder list(long actorId) {
		return get("/api/studio/creations").with(authentication(actor(actorId)));
	}

	/** 성공한 잡 하나와 그에 딸린 작품을 만든다. 실제 흐름과 같은 순서다. */
	private UUID succeeded(long ownerId, String prompt, boolean hidden, Instant createdAt) {
		UUID requestId = insertJob(ownerId, "QUEUED", prompt, createdAt);
		long artworkId = insertArtwork(ownerId, objectKey(requestId), hidden);
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'SUCCEEDED', artwork_id = :artworkId,"
						+ " width = 1344, height = 768, completed_at = CURRENT_TIMESTAMP"
						+ " WHERE request_id = CAST(:id AS uuid)")
				.param("artworkId", artworkId).param("id", requestId.toString()).update();
		return requestId;
	}

	private static String objectKey(UUID requestId) {
		return "works/creations-test/" + requestId + ".png";
	}

	private UUID insertJob(long ownerId, String status, String prompt, Instant createdAt) {
		UUID requestId = UUID.randomUUID();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, created_at)"
						+ " VALUES (CAST(:requestId AS uuid), :userId, 'sdxl-base', :prompt, '', '16:9', 1024,"
						+ " :outputKey, :status, 3, :deadlineAt, :createdAt)")
				.param("requestId", requestId.toString())
				.param("userId", ownerId)
				.param("prompt", prompt)
				.param("outputKey", objectKey(requestId))
				.param("status", status)
				.param("deadlineAt", OffsetDateTime.ofInstant(createdAt.plusSeconds(90), ZoneOffset.UTC))
				.param("createdAt", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC))
				.update();
		return requestId;
	}

	/**
	 * {@code ck_artworks_hidden_at} 이 {@code hidden} 과 {@code hidden_at} 의 짝을 강제한다 —
	 * 숨겼으면 시각이 있어야 하고 안 숨겼으면 없어야 한다. 한쪽만 채우면 INSERT 가 튕긴다.
	 */
	private long insertArtwork(long creatorId, String objectKey, boolean hidden) {
		return jdbc.sql("INSERT INTO artworks (creator_id, title, status, origin, hidden, hidden_at,"
						+ " image_object_key, image_content_type, image_size_bytes, image_width, image_height,"
						+ " image_sha256_hash, upload_expires_at, upload_completed_at) VALUES (:creatorId,"
						+ " 'generated', 'ACTIVE', 'GENERATED', :hidden, :hiddenAt, :objectKey, 'image/png',"
						+ " 1000, 1344, 768, :hash, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("creatorId", creatorId)
				.param("objectKey", objectKey)
				.param("hidden", hidden)
				.param("hiddenAt", hidden ? OffsetDateTime.now(ZoneOffset.UTC) : null)
				.param("hash", String.format("%064x", objectKey.hashCode() & 0xffffffffL))
				.query(Long.class).single();
	}

	/** 닉네임은 2~12자다(ck_users_nickname_length). */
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
