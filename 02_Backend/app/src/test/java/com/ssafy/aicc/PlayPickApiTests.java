package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PairIdGenerator;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * `POST /api/play/{sid}/pick`의 HTTP 계약을 확인한다. 저장·Rating 갱신 자체는
 * {@link VotePickIntegrationTests}가 서비스 수준에서 검증하므로, 여기서는 인증·CSRF·검증·오류 매핑과
 * 응답이 `donePairs`만 담는지를 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PlayPickApiTests {

	private static final Instant NOW = Instant.parse("2026-09-16T01:00:00Z");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private PlaySessionStore sessionStore;

	@Autowired
	private JdbcClient jdbc;

	private long voterId;
	private long creatorId;
	private long styleTagId;
	private long artworkA;
	private long artworkB;

	@BeforeEach
	void seed() {
		voterId = EvaluationFixtures.insertUser(jdbc, "av-" + counter());
		creatorId = EvaluationFixtures.insertUser(jdbc, "ac-" + counter());
		styleTagId = EvaluationFixtures.styleTagId(jdbc, "style-1");
		artworkA = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
		artworkB = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM rating_history WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM votes WHERE voter_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id = :id").param("id", voterId).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN (:a, :b)")
				.param("a", artworkA).param("b", artworkB).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id = :id").param("id", creatorId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:v, :c)").param("v", voterId).param("c", creatorId).update();
	}

	@Test
	void savesTheVoteAndReturnsOnlyTheProgressCount() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), artworkA, 2_140)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.donePairs").value(1))
				// 블라인드 규칙: 진행 중에는 Rating도 창작자도 내려가지 않는다.
				.andExpect(jsonPath("$.data.winner").doesNotExist())
				.andExpect(jsonPath("$.data.loser").doesNotExist())
				.andExpect(jsonPath("$.data.rating").doesNotExist())
				.andExpect(jsonPath("$.data.voteId").doesNotExist());

		assertThat(voteCount()).isEqualTo(1);
	}

	@Test
	void treatsTheSameResubmissionAsTheSameVote() throws Exception {
		Session session = startSessionWithPair();
		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), artworkB, 2_140)))
				.andExpect(status().isOk());

		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), artworkB, 900)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.donePairs").value(1));

		assertThat(voteCount()).isEqualTo(1);
	}

	@Test
	void rejectsADifferentSelectionOnTheSamePair() throws Exception {
		Session session = startSessionWithPair();
		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), artworkA, 2_140)))
				.andExpect(status().isOk());

		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), artworkB, 2_140)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PAIR_ALREADY_ANSWERED"));
	}

	/** api.md 2.5: 체험 Pair는 만료(410)가 아니라 잘못된 선택(400)이다. */
	@Test
	void rejectsADemoPairWithInvalidPairSelection() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(pick(session.sessionId(), body(PairIdGenerator.nextDemo(), artworkA, 2_140)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_PAIR_SELECTION"));

		assertThat(voteCount()).isZero();
	}

	@Test
	void reportsAnUnknownPairAsExpired() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(pick(session.sessionId(), body(PairIdGenerator.next(), artworkA, 2_140)))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("PAIR_EXPIRED"));
	}

	@Test
	void reportsAMissingSessionAsExpired() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(pick("00000000-0000-0000-0000-000000000000", body(session.pairId(), artworkA, 2_140)))
				.andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("VOTE_SESSION_EXPIRED"));
	}

	@Test
	void rejectsASelectionThatIsNotInThePair() throws Exception {
		Session session = startSessionWithPair();
		long otherArtwork = EvaluationFixtures.insertActiveArtwork(jdbc, creatorId, styleTagId);

		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), otherArtwork, 2_140)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_PAIR_SELECTION"));
	}

	@Test
	void forbidsPickingOnAnotherUsersSession() throws Exception {
		Session session = startSessionWithPair();
		long intruder = EvaluationFixtures.insertUser(jdbc, "ax-" + counter());

		mockMvc.perform(post("/api/play/{sid}/pick", session.sessionId())
					.with(authentication(actor(intruder)))
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body(session.pairId(), artworkA, 2_140)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", intruder).update();
	}

	@Test
	void requiresAuthentication() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(post("/api/play/{sid}/pick", session.sessionId())
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body(session.pairId(), artworkA, 2_140)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void requiresCsrfHeader() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(post("/api/play/{sid}/pick", session.sessionId())
					.with(authentication(actor(voterId)))
					.contentType(MediaType.APPLICATION_JSON)
					.content(body(session.pairId(), artworkA, 2_140)))
				.andExpect(status().isForbidden());
	}

	@Test
	void rejectsElapsedTimeOutsideTheAllowedRange() throws Exception {
		Session session = startSessionWithPair();

		mockMvc.perform(pick(session.sessionId(), body(session.pairId(), artworkA, 600_001)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		String withoutElapsed = "{\"pairId\": \"" + session.pairId() + "\", \"winnerId\": \"" + artworkA + "\"}";
		mockMvc.perform(pick(session.sessionId(), withoutElapsed))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void rejectsAWinnerIdThatIsNotANumber() throws Exception {
		Session session = startSessionWithPair();

		String notANumber = "{\"pairId\": \"" + session.pairId() + "\", \"winnerId\": \"abc\", \"elapsedMs\": 1000}";
		mockMvc.perform(pick(session.sessionId(), notANumber))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	/** long 범위를 넘는 19자리 ID. 형식 검증만 하고 파싱하면 NumberFormatException이 500으로 새어 나간다. */
	@Test
	void rejectsAWinnerIdThatOverflowsLong() throws Exception {
		Session session = startSessionWithPair();

		String overflowing = "{\"pairId\": \"" + session.pairId()
				+ "\", \"winnerId\": \"9999999999999999999\", \"elapsedMs\": 1000}";
		mockMvc.perform(pick(session.sessionId(), overflowing))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	private MockHttpServletRequestBuilder pick(String sessionId, String body) {
		return post("/api/play/{sid}/pick", sessionId)
				.with(authentication(actor(voterId)))
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body);
	}

	private static String body(String pairId, long winnerId, int elapsedMs) {
		return "{\"pairId\": \"" + pairId + "\", \"winnerId\": \"" + winnerId
				+ "\", \"elapsedMs\": " + elapsedMs + "}";
	}

	private static UsernamePasswordAuthenticationToken actor(long userId) {
		AuthenticatedPrincipal principal = () -> userId;
		return new UsernamePasswordAuthenticationToken(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}

	/** 추첨기를 거치지 않고 두 작품을 직접 지정해 Redis 세션과 Pair 하나를 만든다. */
	private Session startSessionWithPair() {
		PlaySessionState state = PlaySessionState.start(voterId, styleTagId, PlayMode.RECOMMENDED, 10, NOW);
		sessionStore.create(state);
		List<IssuedPair> issued = sessionStore
				.issue(state.sessionId(), List.of(new DrawnPair(artworkA, artworkB, false, GapBand.NEAR, 0)))
				.issued();
		assertThat(issued).hasSize(1);
		return new Session(state.sessionId(), issued.get(0).pairId());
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
