package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.application.RewardPort;
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStatus;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * `POST /api/play/{sid}/finish`(api.md 2.6). 멱등성, 보상 멱등키 1회 발급, 그리고 이 화면에서
 * 처음 공개되는 창작자·Rating이 규칙을 지키는지 본다.
 */
@Import(TestcontainersConfiguration.class)
// 보류 사유는 어느 RewardPort 구현이 뜨는지에 달렸다. 플래그를 고정하지 않으면 셸에 .env 의
// BLOCKCHAIN_ENABLED=true 가 남은 개발 기계에서만 WALLET_NOT_LINKED 가 나와 CI 와 결과가 갈린다.
@SpringBootTest(properties = "aicc.blockchain.enabled=false")
@AutoConfigureMockMvc
class PlayFinishApiTests {

	private static final Instant NOW = Instant.parse("2026-09-16T01:00:00Z");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private PlaySessionStore sessionStore;

	@Autowired
	private JdbcClient jdbc;

	@MockitoSpyBean
	private RewardPort rewardPort;

	private long voterId;
	private long creatorId;
	private long styleTagId;
	private long artworkA;
	private long artworkB;

	@BeforeEach
	void seed() {
		voterId = EvaluationFixtures.insertUser(jdbc, "fv-" + counter());
		creatorId = EvaluationFixtures.insertUser(jdbc, "fc-" + counter());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-1");
		artworkA = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		artworkB = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM rating_history WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM user_sanctions WHERE user_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM votes WHERE voter_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", creatorId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:v, :c)").param("v", voterId).param("c", creatorId).update();
	}

	@Test
	void completesTheSessionAndRevealsThePickedWork() throws Exception {
		Session session = startSessionWithPair();
		pick(session, artworkA);

		mockMvc.perform(finish(session.sessionId(), voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(1))
				.andExpect(jsonPath("$.data.tokensEarned").value(0))
				.andExpect(jsonPath("$.data.tokenBalance").value(0))
				.andExpect(jsonPath("$.data.withheldReason").value("REWARD_NOT_CONNECTED"))
				.andExpect(jsonPath("$.data.picked", hasSize(1)))
				.andExpect(jsonPath("$.data.picked[0].workId").value(String.valueOf(artworkA)))
				.andExpect(jsonPath("$.data.picked[0].thumbUrl", startsWith("http")))
				.andExpect(jsonPath("$.data.picked[0].width").value(1024))
				// 창작자는 gallery와 같은 객체 형태다. 평면 creatorHandle은 쓰지 않는다.
				.andExpect(jsonPath("$.data.picked[0].creator.userId").value(String.valueOf(creatorId)))
				.andExpect(jsonPath("$.data.picked[0].creator.nickname").isString())
				.andExpect(jsonPath("$.data.picked[0].creator.isMentor").value(false))
				.andExpect(jsonPath("$.data.picked[0].creatorHandle").doesNotExist())
				// 경기 1회짜리 작품은 측정 중이라 점수를 공개하지 않는다(RTG-02).
				.andExpect(jsonPath("$.data.picked[0].rating").doesNotExist());

		assertThat(sessionStatus()).isEqualTo("COMPLETED");
		assertThat(finishedAt()).isNotNull();
		assertThat(rewardClaimId()).isNotNull();
		assertThat(sessionStore.find(session.sessionId()).map(PlaySessionState::status))
				.contains(PlaySessionStatus.COMPLETED);
	}

	/** 경기 10회를 채우면 점수가 공개된다. */
	@Test
	void revealsTheRatingOnceTheWorkHasEnoughMatches() throws Exception {
		Session session = startSessionWithPair();
		pick(session, artworkA);
		jdbc.sql("UPDATE artwork_ratings SET comparison_count = 10, wins = 10, losses = 0, rating_milli = 1234567 "
						+ "WHERE artwork_id = :id")
				.param("id", artworkA).update();

		mockMvc.perform(finish(session.sessionId(), voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.picked[0].rating").value(1234));
	}

	@Test
	void repeatsTheSameResultAndClaimsTheRewardOnlyOnce() throws Exception {
		Session session = startSessionWithPair();
		pick(session, artworkA);
		mockMvc.perform(finish(session.sessionId(), voterId)).andExpect(status().isOk());
		Long firstClaim = rewardClaimId();

		mockMvc.perform(finish(session.sessionId(), voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(1))
				.andExpect(jsonPath("$.data.picked", hasSize(1)));

		assertThat(rewardClaimId()).isEqualTo(firstClaim);
		assertThat(voteCount()).isEqualTo(1);
	}

	/**
	 * <b>제재 중에 끝낸 세션은 보상을 요청하지 않고, 보류했다고 적는다.</b> 적지 않으면 원격 모드의
	 * 재전송 worker 가 제재가 풀린 뒤 이 청구를 보상한다(MSA 1단계).
	 */
	@Test
	void withholdsTheRewardOfASanctionedVoterAndRecordsIt() throws Exception {
		jdbc.sql("INSERT INTO user_sanctions (user_id, status, decided_by) VALUES (:u, 'REWARD_BLOCKED', :a)")
				.param("u", voterId).param("a", creatorId).update();
		Session session = startSessionWithPair();
		pick(session, artworkA);

		mockMvc.perform(finish(session.sessionId(), voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.withheldReason").value("REWARD_SANCTIONED"));

		verify(rewardPort).withheld(rewardClaimId());
		verify(rewardPort, never()).requestSessionReward(anyLong(), anyLong(), anyInt());
	}

	/** 화면만 열고 나간 세션. DB 행이 없으므로 보상도 결과도 없다. */
	@Test
	void completesASessionThatNeverRecordedAPick() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(finish(session.sessionId(), voterId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.pairsDone").value(0))
				.andExpect(jsonPath("$.data.picked", hasSize(0)))
				// 보상을 청구하지 않았으므로 "지급 보류"도 아니다.
				.andExpect(jsonPath("$.data.withheldReason").doesNotExist());

		assertThat(sessionRowCount()).isZero();
		assertThat(sessionStore.find(session.sessionId()).map(PlaySessionState::status))
				.contains(PlaySessionStatus.COMPLETED);
	}

	/**
	 * DB 행이 없는 세션은 소유자 확인을 Redis로만 할 수 있다. 이 경로가 뚫리면 남의 세션을
	 * 아무나 완료시킬 수 있다. pick을 먼저 하는 테스트는 DB 행 경로만 타므로 여기를 못 잡는다.
	 */
	@Test
	void forbidsFinishingAnotherUsersSessionThatHasNoPickYet() throws Exception {
		Session session = startSessionWithPair();
		long intruder = EvaluationFixtures.insertUser(jdbc, "fz-" + counter());

		mockMvc.perform(finish(session.sessionId(), intruder))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// 침입자의 요청이 세션을 완료시키지도 않았다.
		assertThat(sessionStore.find(session.sessionId()).map(PlaySessionState::status))
				.contains(PlaySessionStatus.ACTIVE);

		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", intruder).update();
	}

	/**
	 * 보상 1회를 보장하는 것은 `uk_play_sessions_reward_claim`이 아니라 세션 행 비관적 잠금과
	 * status 판정이다(그 제약은 세션 간 키 중복만 막는다). 동시 요청에서도 `nextval`이 한 번만 소비되고
	 * `reward_claim_id`가 하나여야 한다.
	 */
	@Test
	void keepsOneRewardClaimUnderConcurrentFinish() throws Exception {
		Session session = startSessionWithPair();
		pick(session, artworkA);

		CountDownLatch gate = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			List<CompletableFuture<Integer>> calls = List.of(
					finishAsync(session.sessionId(), gate, executor),
					finishAsync(session.sessionId(), gate, executor));
			gate.countDown();
			for (CompletableFuture<Integer> call : calls) {
				assertThat(call.get(20, TimeUnit.SECONDS)).isEqualTo(200);
			}
		} finally {
			executor.shutdown();
			assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
		}

		// 두 요청 모두 같은 claim의 상태를 조회하지만, 멱등키는 하나만 남는다.
		verify(rewardPort, times(2)).requestSessionReward(anyLong(), anyLong(), anyInt());
		assertThat(rewardClaimId()).isNotNull();
		assertThat(sessionStatus()).isEqualTo("COMPLETED");
	}

	@Test
	void reportsAMissingSessionAsExpired() throws Exception {
		mockMvc.perform(finish("00000000-0000-0000-0000-000000000000", voterId))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_EXPIRED"));
	}

	@Test
	void forbidsFinishingAnotherUsersSession() throws Exception {
		Session session = startSessionWithPair();
		pick(session, artworkA);
		long intruder = EvaluationFixtures.insertUser(jdbc, "fx-" + counter());

		mockMvc.perform(finish(session.sessionId(), intruder))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", intruder).update();
	}

	@Test
	void requiresAuthenticationAndCsrf() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(post("/api/play/{sid}/finish", session.sessionId()).with(csrf()))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/play/{sid}/finish", session.sessionId())
					.with(authentication(actor(voterId))))
				.andExpect(status().isForbidden());
	}

	private CompletableFuture<Integer> finishAsync(String sessionId, CountDownLatch gate, ExecutorService executor) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				gate.await();
				return mockMvc.perform(finish(sessionId, voterId)).andReturn().getResponse().getStatus();
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(exception);
			} catch (Exception exception) {
				throw new IllegalStateException(exception);
			}
		}, executor);
	}

	private void pick(Session session, long winner) throws Exception {
		mockMvc.perform(post("/api/play/{sid}/pick", session.sessionId())
					.with(authentication(actor(voterId)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"pairId\": \"" + session.pairId() + "\", \"winnerId\": \"" + winner
							+ "\", \"elapsedMs\": 2140}"))
				.andExpect(status().isOk());
	}

	private MockHttpServletRequestBuilder finish(String sessionId, long userId) {
		return post("/api/play/{sid}/finish", sessionId)
				.with(authentication(actor(userId)))
				.with(csrf());
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	private Session startSessionWithPair() {
		PlaySessionState state = PlaySessionState.start(voterId, styleTagId, PlayMode.RECOMMENDED, 10, NOW);
		sessionStore.create(state);
		List<IssuedPair> issued = sessionStore
				.issue(state.sessionId(), List.of(new DrawnPair(artworkA, artworkB, false, GapBand.NEAR, 0)))
				.issued();
		assertThat(issued).hasSize(1);
		return new Session(state.sessionId(), issued.get(0).pairId());
	}

	private String sessionStatus() {
		return jdbc.sql("SELECT status FROM play_sessions WHERE user_id = :id").param("id", voterId)
				.query(String.class).single();
	}

	private Instant finishedAt() {
		return jdbc.sql("SELECT finished_at FROM play_sessions WHERE user_id = :id").param("id", voterId)
				.query(Instant.class).single();
	}

	private Long rewardClaimId() {
		return jdbc.sql("SELECT reward_claim_id FROM play_sessions WHERE user_id = :id").param("id", voterId)
				.query(Long.class).single();
	}

	private long sessionRowCount() {
		return jdbc.sql("SELECT COUNT(*) FROM play_sessions WHERE user_id = :id").param("id", voterId)
				.query(Long.class).single();
	}

	private long voteCount() {
		return jdbc.sql("SELECT COUNT(*) FROM votes WHERE voter_id = :id").param("id", voterId)
				.query(Long.class).single();
	}

	private static long counter() {
		return System.nanoTime() % 100_000;
	}

	private record Session(String sessionId, String pairId) {
	}
}
