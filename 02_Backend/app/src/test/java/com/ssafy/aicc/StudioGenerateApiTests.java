package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.studio.application.GpuJobPublisher;
import com.ssafy.aicc.studio.application.TokenBalancePort;

/**
 * `POST /api/studio/generate`(`docs/features/studio-image-generation.md` 1절 ①).
 *
 * <p>브로커는 띄우지 않는다. 발행 포트를 mock으로 두고 <b>무엇을 발행하는지</b>를 본다 —
 * 메시지 필드가 하나만 어긋나도 워커는 `BAD_REQUEST` 로 돌려준다.
 */
@Import(TestcontainersConfiguration.class)
// 리퍼는 app/src/test/resources/application.properties 에서 전역으로 꺼져 있다.
// 여기 properties 로 또 쓰면 값은 같은데 컨텍스트 캐시 키만 갈라져 기동이 한 번 더 든다.
@SpringBootTest
@AutoConfigureMockMvc
class StudioGenerateApiTests {

	private static final String FAST = "sdxl-lightning-4";
	private static final String BASE = "sdxl-base";

	/**
	 * {@code BASE} 모델의 단가. <b>숫자를 박지 않는다.</b>
	 *
	 * <p>전에는 3 을 그대로 적어 두어서, 토큰 경제를 손보느라 단가를 올리자
	 * 이 파일에서만 시험 여섯 개가 깨졌다(2026-09-23, 3 → 30 T). 시험이 확인하려는
	 * 것은 「홀드가 단가만큼 잡히는가」이지 「단가가 3 인가」가 아니다.
	 */
	private int basePrice;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private GpuJobPublisher publisher;

	@MockitoBean
	private TokenBalancePort tokenBalancePort;

	private long userId;

	@BeforeEach
	void seed() {
		basePrice = jdbc.sql("SELECT price_token FROM studio_models WHERE id = :id")
				.param("id", BASE).query(Integer.class).single();
		// 닉네임은 2~12자다(ck_users_nickname_length).
		userId = jdbc.sql("INSERT INTO users (nickname) VALUES (:nickname) RETURNING id")
				.param("nickname", "gn-" + java.util.UUID.randomUUID().toString().substring(0, 8))
				.query(Long.class).single();
		// 기본은 "잔액을 모른다". 체인이 꺼진 로컬과 같은 상태다.
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.empty());
	}

	/**
	 * 기준 그림 시험이 만든 <b>남의 계정</b>. 여기 담아 두고 같이 지운다.
	 *
	 * <p>안 지우면 그 작품이 {@code fk_artworks_creator} 로 사용자를 잡고 있어,
	 * 사용자를 지우는 <b>다른 시험</b>이 통째로 깨진다 — 실제로 identity 쪽 여섯 클래스가
	 * 그렇게 무너졌다. 이 시험은 {@code @Transactional} 이 아니라 스스로 치워야 한다.
	 */
	private final List<Long> extraUsers = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
		for (Long extra : extraUsers) {
			jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", extra).update();
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", extra).update();
		}
		extraUsers.clear();
	}

	@Test
	void queuesTheJobAndAnswersWithTheHold() throws Exception {
		mockMvc.perform(generate(BASE, "16:9", 1024))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.data.jobId").isString())
				// 단가는 V11 시드 기준. 프론트가 빼서 계산하지 않으므로 서버가 준다.
				.andExpect(jsonPath("$.data.holdAmount").value(basePrice))
				.andExpect(jsonPath("$.data.balanceAfterHold").value(0));

		Map<String, Object> job = onlyJob();
		assertThat(job.get("status")).isEqualTo("QUEUED");
		assertThat(job.get("hold_amount")).isEqualTo(basePrice);
		assertThat(job.get("model_id")).isEqualTo(BASE);
		assertThat(job.get("completed_at")).isNull();
	}

	/** 저장 위치는 BE가 정한다. 재배달돼도 같은 키를 덮어써 멱등하다(설계 문서 4절). */
	@Test
	void decidesTheOutputKeyItself() throws Exception {
		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());

		Map<String, Object> job = onlyJob();
		assertThat(job.get("output_key"))
				.isEqualTo("works/%d/%s.png".formatted(userId, job.get("request_id")));
	}

	/** 워커가 읽는 필드. 계약의 정본은 `05_ML/worker/README.md` 2절이다. */
	@Test
	void publishesTheMessageTheWorkerExpects() throws Exception {
		mockMvc.perform(generate(FAST, "4:5", 1536)).andExpect(status().isAccepted());

		ArgumentCaptor<GpuJobPublisher.GenerateJobMessage> captor =
				ArgumentCaptor.forClass(GpuJobPublisher.GenerateJobMessage.class);
		verify(publisher).publishGenerate(captor.capture());
		GpuJobPublisher.GenerateJobMessage message = captor.getValue();

		assertThat(message.jobId()).isEqualTo(String.valueOf(onlyJob().get("request_id")));
		assertThat(message.modelId()).isEqualTo(FAST);
		assertThat(message.aspect()).isEqualTo("4:5");
		assertThat(message.resolution()).isEqualTo(1536);
		// seed -1은 "무작위로 고르고 실제로 쓴 값을 알려 달라"는 뜻이다.
		assertThat(message.seed()).isEqualTo(-1L);
		assertThat(message.outputKey()).startsWith("works/" + userId + "/");
	}

	/*
	 * ── 기준 그림에서 고치기 ──────────────────────────────────
	 *
	 * 시드를 고정해도 구도가 안 남던 문제 때문에 생겼다. 고쳐가기는 새로 그리는 것이
	 * 아니라 **그 그림을 고치는** 것이라, 바탕이 무엇인지 알려줘야 한다.
	 *
	 * ⚠️ 그림 자체(base64)는 받지 않는다. 1024급 PNG 는 base64 로 수 MB 라 Spring 과
	 *    RabbitMQ 가 그 크기를 그대로 나른다. **큐에는 키만 오간다.**
	 */

	/** 내 작품을 기준으로 주면 <b>저장 키</b>가 큐로 간다. 이 시험이 이 변경의 핵심이다. */
	@Test
	void sendsTheBaseImageKeyToTheWorker() throws Exception {
		long baseId = myArtwork();

		mockMvc.perform(generateWithBase(BASE, String.valueOf(baseId)))
				.andExpect(status().isAccepted());

		assertThat(published().initKey()).isEqualTo("works/" + userId + "/base.png");
	}

	/** 안 보내면 빈 문자열이다. 새로 그리는 평소 경로가 그대로여야 한다. */
	@Test
	void sendsAnEmptyKeyWhenThereIsNoBase() throws Exception {
		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());

		assertThat(published().initKey()).isEmpty();
	}

	/**
	 * <b>남의 작품은 기준으로 못 쓴다.</b>
	 *
	 * <p>id 만으로 꺼내면 순차 id 를 찍어 남의 비공개 작품을 바탕으로 삼을 수 있고,
	 * 그러면 그 구도가 새 그림에 그대로 남는다.
	 *
	 * <p>거절이 아니라 <b>무시</b>다 — 기준 그림은 부속이라 이것 때문에 생성을 막으면
	 * 사용자가 이유를 모른 채 튕긴다. 그냥 새로 그린다.
	 */
	@Test
	void ignoresSomeoneElsesArtworkAsABase() throws Exception {
		long theirs = someoneElsesArtwork();

		mockMvc.perform(generateWithBase(BASE, String.valueOf(theirs)))
				.andExpect(status().isAccepted());

		assertThat(published().initKey()).isEmpty();
	}

	/** 숫자가 아닌 값도 조용히 넘긴다. 화면이 목 데이터의 `fake-1` 을 보낼 수 있다. */
	@Test
	void ignoresABaseIdThatIsNotANumber() throws Exception {
		mockMvc.perform(generateWithBase(BASE, "fake-1")).andExpect(status().isAccepted());

		assertThat(published().initKey()).isEmpty();
	}

	/**
	 * 서버 데드라인은 프론트 폴링 상한(120초)보다 짧아야 한다. 길면 화면이 먼저 포기하고
	 * 「토큰은 곧 돌아옵니다」가 정상 경로에서 뜬다(설계 문서 6절).
	 */
	@Test
	void setsADeadlineShorterThanTheFrontendPollingCap() throws Exception {
		Instant before = Instant.now();
		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());

		// listOfRows() 는 timestamptz 를 java.sql.Timestamp 로 준다. OffsetDateTime 이 아니다.
		Instant deadline = ((Timestamp) onlyJob().get("deadline_at")).toInstant();
		assertThat(deadline).isBetween(before.plusSeconds(85), before.plusSeconds(95));
	}

	/**
	 * 모델이 지원하지 않는 조합은 <b>홀드 전에</b> 막는다. AI 서버의 resolve()가 예외를 던지는
	 * 값이고, 환불 경로가 없으므로 토큰을 잡은 뒤에 알면 늦는다.
	 */
	@Test
	void rejectsAnOptionTheModelDoesNotSupport() throws Exception {
		mockMvc.perform(generate(BASE, "2:3", 1024))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		mockMvc.perform(generate(BASE, "1:1", 2048))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		assertThat(jobCount()).isZero();
		verify(publisher, never()).publishGenerate(any());
	}

	@Test
	void rejectsAnUnknownModel() throws Exception {
		mockMvc.perform(generate("sdxl-does-not-exist", "1:1", 1024))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		assertThat(jobCount()).isZero();
	}

	/** 비활성 모델은 화면 목록에 없지만 요청은 올 수 있다. 존재 자체를 알리지 않는다. */
	@Test
	void rejectsAModelTurnedOff() throws Exception {
		jdbc.sql("UPDATE studio_models SET is_active = false WHERE id = :id").param("id", BASE).update();
		try {
			mockMvc.perform(generate(BASE, "1:1", 1024))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		} finally {
			jdbc.sql("UPDATE studio_models SET is_active = true WHERE id = :id").param("id", BASE).update();
		}
	}

	/**
	 * 오류 코드 철자가 프론트 `client.ts` 의 CODE_MAP·KNOWN 에 있어야 화면 문구가 나온다.
	 * 목록에 없는 값은 전부 UNKNOWN 으로 떨어져 「지금은 만들 수 없습니다」만 뜬다.
	 */
	@Test
	void usesErrorCodesTheFrontendKnows() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(0));

		// CODE_MAP 에 있는 철자들이다. 바꾸면 화면에서 문구가 사라진다.
		mockMvc.perform(generate("nope", "1:1", 1024))
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mockMvc.perform(generate(BASE, "2:3", 1024))
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		// KNOWN 에 그대로 있는 철자다.
		mockMvc.perform(generate(BASE, "1:1", 1024))
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_TOKEN"));
	}

	/** 잔액을 알 수 있을 때만 막는다. details 가 있어야 화면이 "N개 모자랍니다"를 만든다. */
	@Test
	void refusesWhenTheBalanceIsKnownAndTooLow() throws Exception {
		// 한 장 값에서 1 모자란다
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(basePrice - 1L));

		mockMvc.perform(generate(BASE, "1:1", 1024))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_TOKEN"))
				.andExpect(jsonPath("$.details.required").value(basePrice))
				.andExpect(jsonPath("$.details.balance").value(basePrice - 1));

		assertThat(jobCount()).isZero();
	}

	/** 이미 잡아 둔 홀드는 가용 잔액에서 빠진다. 같은 잔액으로 두 번 사지 못한다. */
	@Test
	void countsExistingHoldsAgainstTheBalance() throws Exception {
		// 한 장은 되고 두 장은 안 되는 잔액
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(basePrice + 2L));

		mockMvc.perform(generate(BASE, "1:1", 1024))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.data.balanceAfterHold").value(2));  // basePrice + 2 - basePrice

		mockMvc.perform(generate(BASE, "1:1", 1024))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.details.balance").value(2));
	}

	/** 실패·만료 잡은 홀드가 풀린 것이므로 가용 잔액을 깎지 않는다. */
	@Test
	void ignoresHoldsOfFinishedJobs() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(basePrice));
		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'FAILED', error_code = 'GEN_TIMEOUT',"
						+ " completed_at = CURRENT_TIMESTAMP WHERE user_id = :id")
				.param("id", userId).update();

		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());
	}

	/**
	 * 성공한 잡의 홀드는 30분이 지나면 만료된다(설계 문서 6절). settle 이 붙기 전까지 이것이
	 * 유일한 해제 경로다 — 없으면 생성에 성공할 때마다 잔액이 영구히 줄어 사용자가 잠긴다.
	 */
	@Test
	void expiresTheHoldOfASucceededJobAfterThirtyMinutes() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(basePrice));
		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());
		// 성공으로 끝났지만 아직 정산되지 않은 잡. 31분 전에 끝났다.
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'SUCCEEDED',"
						+ " completed_at = CURRENT_TIMESTAMP - INTERVAL '31 minutes' WHERE user_id = :id")
				.param("id", userId).update();

		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());
	}

	/** 30분이 지나지 않았으면 아직 잡고 있다. 그 사이에 settle 이 오면 정산된다. */
	@Test
	void keepsTheHoldOfARecentlySucceededJob() throws Exception {
		when(tokenBalancePort.balanceOf(userId)).thenReturn(OptionalLong.of(basePrice));
		mockMvc.perform(generate(BASE, "1:1", 1024)).andExpect(status().isAccepted());
		jdbc.sql("UPDATE studio_generate_jobs SET status = 'SUCCEEDED',"
						+ " completed_at = CURRENT_TIMESTAMP - INTERVAL '5 minutes' WHERE user_id = :id")
				.param("id", userId).update();

		mockMvc.perform(generate(BASE, "1:1", 1024))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_TOKEN"));
	}

	/** 발행이 실패하면 잡을 내려 홀드를 돌려준다. 리퍼를 90초 기다리게 두지 않는다. */
	@Test
	void releasesTheHoldWhenPublishingFails() throws Exception {
		doThrow(new IllegalStateException("broker down")).when(publisher).publishGenerate(any());

		mockMvc.perform(generate(BASE, "1:1", 1024))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("EXTERNAL_SERVICE_UNAVAILABLE"));

		Map<String, Object> job = onlyJob();
		assertThat(job.get("status")).isEqualTo("FAILED");
		assertThat(job.get("error_code")).isEqualTo("QUEUE_UNAVAILABLE");
		assertThat(job.get("completed_at")).isNotNull();
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(post("/api/studio/generate").with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(BASE, "1:1", 1024)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void rejectsABlankPrompt() throws Exception {
		mockMvc.perform(post("/api/studio/generate").with(authentication(actor())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"modelId\":\"" + BASE
								+ "\",\"prompt\":\"  \",\"negative\":\"\",\"aspect\":\"1:1\",\"resolution\":1024}"))
				.andExpect(status().isBadRequest());

		assertThat(jobCount()).isZero();
	}

	private MockHttpServletRequestBuilder generate(String modelId, String aspect, int resolution) {
		return post("/api/studio/generate").with(authentication(actor())).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body(modelId, aspect, resolution));
	}

	private static String body(String modelId, String aspect, int resolution) {
		return "{\"modelId\":\"" + modelId + "\",\"prompt\":\"a watercolor cat\",\"negative\":\"\",\"aspect\":\""
				+ aspect + "\",\"resolution\":" + resolution + "}";
	}

	private MockHttpServletRequestBuilder generateWithBase(String modelId, String baseWorkId) {
		return post("/api/studio/generate").with(authentication(actor())).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"modelId\":\"" + modelId + "\",\"prompt\":\"a watercolor cat\","
						+ "\"negative\":\"\",\"aspect\":\"1:1\",\"resolution\":1024,"
						+ "\"baseWorkId\":\"" + baseWorkId + "\"}");
	}

	private GpuJobPublisher.GenerateJobMessage published() {
		ArgumentCaptor<GpuJobPublisher.GenerateJobMessage> captor =
				ArgumentCaptor.forClass(GpuJobPublisher.GenerateJobMessage.class);
		verify(publisher).publishGenerate(captor.capture());
		return captor.getValue();
	}

	private long myArtwork() {
		return artwork(userId, "works/" + userId + "/base.png");
	}

	private long someoneElsesArtwork() {
		long otherId = jdbc.sql("INSERT INTO users (nickname) VALUES (:n) RETURNING id")
				.param("n", "남-" + java.util.UUID.randomUUID().toString().substring(0, 6))
				.query(Long.class).single();
		extraUsers.add(otherId);
		return artwork(otherId, "works/" + otherId + "/theirs.png");
	}

	/** {@code ck_artworks_upload_state} 가 업로드가 끝난 상태에 치수·해시까지 요구한다. */
	private long artwork(long creatorId, String objectKey) {
		return jdbc.sql("""
				INSERT INTO artworks (
				    creator_id, title, origin, status, image_object_key, image_original_filename,
				    image_content_type, image_size_bytes, image_width, image_height,
				    image_sha256_hash, upload_expires_at, upload_completed_at
				)
				VALUES (:u, '기준 그림', 'GENERATED', 'ACTIVE', :k, 'x.png', 'image/png',
				        1024, 1024, 1024, :s,
				        CURRENT_TIMESTAMP + INTERVAL '15 minutes', CURRENT_TIMESTAMP)
				RETURNING id""")
				.param("u", creatorId).param("k", objectKey)
				// uk_artworks_creator_image_hash 가 있다. 작품마다 달라야 한다.
				.param("s", java.util.UUID.randomUUID().toString().replace("-", "")
						+ java.util.UUID.randomUUID().toString().replace("-", ""))
				.query(Long.class).single();
	}

	private Map<String, Object> onlyJob() {
		List<Map<String, Object>> rows = jdbc.sql("SELECT * FROM studio_generate_jobs WHERE user_id = :id")
				.param("id", userId)
				.query()
				.listOfRows();
		assertThat(rows).hasSize(1);
		return rows.get(0);
	}

	private int jobCount() {
		return jdbc.sql("SELECT CAST(COUNT(*) AS integer) FROM studio_generate_jobs WHERE user_id = :id")
				.param("id", userId)
				.query(Integer.class).single();
	}

	private UsernamePasswordAuthenticationToken actor() {
		long id = userId;
		AuthenticatedPrincipal principal = () -> id;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
