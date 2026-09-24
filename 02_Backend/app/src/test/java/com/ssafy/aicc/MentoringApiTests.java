package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.mentoring.adapter.MentoringBlockchainClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;
import com.ssafy.aicc.mentoring.service.RemoteMentoringRefundReconciler;
import com.ssafy.aicc.mentoring.service.RemoteMentoringReleaseReconciler;

/**
 * 멘토링(SC-20 ~ SC-22).
 *
 * <p><b>돈이 실제로 잠겼는지를 서버가 확인해야 한다.</b> 예치는 멘티가 직접 서명하므로 우리
 * 릴레이어 기록에 없다. 영수증 없이 요청을 세우면 <b>토큰이 안 들어왔는데 멘토가 일하게</b>
 * 된다.
 *
 * <p>영수증 내용 판정(남이 건 예치·엉뚱한 멘토·되돌림)은 Blockchain Service 가 한다 —
 * {@code MentoringRequestedEventDecoderTest}. 여기서는 app 이 <b>요청자와 멘토의 지갑으로</b> 확인을
 * 맡기는지, 거절·대기 답을 어떻게 돌려주는지, 같은 영수증 재사용을 막는지 본다.
 *
 * <p>지급은 반대다. 답변이 등록됐다는 것은 오프체인 사실이라 릴레이어가 대신 서명한다.
 * 그래서 답변 때 지급 의도를 실제로 보내는지, 그게 실패해도 <b>답변은 남는지</b>를 본다 —
 * 멘토가 쓴 글을 버리면 같은 일을 다시 시켜야 한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.blockchain.remote.enabled=true",
		"aicc.blockchain.remote.base-url=http://localhost:1",
		"aicc.blockchain.remote.internal-key=test",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.mentoring-release.enabled=true",
		// 재전송 스캔이 테스트 중에 목을 부르지 않게 한다. 답변 직후 전달만 본다
		"aicc.blockchain.mentoring-release.reconciliation-delay=1h",
		"aicc.blockchain.mentoring-refund.enabled=true",
		"aicc.blockchain.mentoring-refund.reconciliation-delay=1h"
})
@AutoConfigureMockMvc
class MentoringApiTests {

	private static final String ASKER_WALLET = "0xaaa0000000000000000000000000000000000001";
	private static final String MENTOR_WALLET = "0xbbb0000000000000000000000000000000000002";
	private static final String STRANGER_WALLET = "0xccc0000000000000000000000000000000000003";
	private static final String TX = "0x" + "33".repeat(32);

	private static final long ESCROW_REQUEST_ID = 1L;
	private static final int PRICE = 190;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private MentoringBlockchainClient blockchain;

	@Autowired
	private RemoteMentoringReleaseReconciler releaseReconciler;

	@Autowired
	private RemoteMentoringRefundReconciler refundReconciler;

	private long askerId;
	private long mentorId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		askerId = insertUser("as", ASKER_WALLET, false);
		mentorId = insertUser("me", MENTOR_WALLET, true);
		styleTagId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM mentoring_threads WHERE asker_id IN (:a, :b) OR mentor_id IN (:a, :b)")
				.param("a", askerId).param("b", mentorId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)")
				.param("a", askerId).param("b", mentorId).update();
	}

	// ── 요청 = 예치 ──────────────────────────────────────────

	@Test
	void createsAThreadOnlyAfterTheEscrowIsVerified() throws Exception {
		givenEscrow();

		mockMvc.perform(ask(TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.threadId").isString())
				// 금액은 체인이 정한다. 화면이 보낸 값이 아니다
				.andExpect(jsonPath("$.data.escrowed").value(PRICE))
				.andExpect(jsonPath("$.data.expiresAt").isString());

		org.assertj.core.api.Assertions.assertThat(threadCount()).isEqualTo(1);
		// 요청자와 고른 멘토의 지갑으로 확인해야 남의 예치·엉뚱한 멘토의 예치가 걸러진다
		verify(blockchain).verifyMentoringEscrow(TX, ASKER_WALLET, MENTOR_WALLET);
	}

	/** Blockchain Service 가 영수증을 거절하면 400 이고 요청은 안 선다. */
	@Test
	void rejectsAnEscrowTheVerifierRefuses() throws Exception {
		when(blockchain.verifyMentoringEscrow(anyString(), anyString(), anyString()))
				.thenThrow(new BusinessException(CommonErrorCode.VALIDATION_FAILED, "예치 영수증을 확인하지 못했습니다."));
		mockMvc.perform(ask(TX)).andExpect(status().isBadRequest());
		org.assertj.core.api.Assertions.assertThat(threadCount()).isZero();
	}

	/** 아직 블록에 없으면 <b>409</b> 다. 화면이 같은 해시로 다시 부른다. */
	@Test
	void asksToRetryWhileTheEscrowIsNotMinedYet() throws Exception {
		when(blockchain.verifyMentoringEscrow(anyString(), anyString(), anyString()))
				.thenThrow(new BusinessException(CommonErrorCode.CONFLICT, "예치가 아직 확인되지 않았습니다."));
		mockMvc.perform(ask(TX)).andExpect(status().isConflict());
		org.assertj.core.api.Assertions.assertThat(threadCount()).isZero();
	}

	/** 같은 영수증으로 두 요청을 세울 수 없다. 두 번째는 첫 번째를 그대로 돌려준다. */
	@Test
	void reusesTheSameThreadForTheSameReceipt() throws Exception {
		givenEscrow();

		String first = threadIdOf(mockMvc.perform(ask(TX)).andReturn().getResponse().getContentAsString());
		String again = threadIdOf(mockMvc.perform(ask(TX)).andReturn().getResponse().getContentAsString());

		org.assertj.core.api.Assertions.assertThat(again).isEqualTo(first);
		org.assertj.core.api.Assertions.assertThat(threadCount()).isEqualTo(1);
	}

	// ── 대화 ────────────────────────────────────────────────

	@Test
	void showsTheThreadToBothSidesAndHidesItFromOthers() throws Exception {
		long threadId = escrowedThread();

		mockMvc.perform(get("/api/mentorings/" + threadId).with(authentication(actor(askerId))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.myRole").value("asker"))
				.andExpect(jsonPath("$.data.price").value(PRICE))
				.andExpect(jsonPath("$.data.minutesLeft").isNumber())
				.andExpect(jsonPath("$.data.archiveShare.mentor").isNumber());

		mockMvc.perform(get("/api/mentorings/" + threadId).with(authentication(actor(mentorId))))
				.andExpect(jsonPath("$.data.myRole").value("mentor"));

		long stranger = insertUser("st", STRANGER_WALLET, false);
		try {
			mockMvc.perform(get("/api/mentorings/" + threadId).with(authentication(actor(stranger))))
					.andExpect(status().isNotFound());
		} finally {
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", stranger).update();
		}
	}

	/** 받은 요청함은 멘토의 것이다. 요청자에게는 안 보인다. */
	@Test
	void putsTheRequestInTheMentorsInbox() throws Exception {
		escrowedThread();

		mockMvc.perform(get("/api/mentorings/inbox").with(authentication(actor(mentorId))))
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.todayCount").value(1))
				.andExpect(jsonPath("$.data.dailyLimit").isNumber())
				.andExpect(jsonPath("$.data.items[0].minutesLeft").isNumber());

		mockMvc.perform(get("/api/mentorings/inbox").with(authentication(actor(askerId))))
				.andExpect(jsonPath("$.data.items").isEmpty());

		mockMvc.perform(get("/api/mentorings/mine").with(authentication(actor(askerId))))
				.andExpect(jsonPath("$.data.items.length()").value(1));
	}

	// ── 답변 = 지급 ──────────────────────────────────────────

	/** 답변하면 <b>Blockchain Service 에 지급 의도를 보낸다.</b> 릴레이어 서명은 그쪽이 한다. */
	@Test
	void paysTheMentorWhenTheAnswerLands() throws Exception {
		long threadId = escrowedThread();

		mockMvc.perform(post("/api/mentorings/" + threadId + "/answer")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"번짐은 종이가 마르기 전에 잡습니다\"}")
						.with(authentication(actor(mentorId))).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("ANSWERED"))
				.andExpect(jsonPath("$.data.answer.text").isString())
				// 아직 올리는 경로가 없다. 배열이 비어 있어야 화면이 선다
				.andExpect(jsonPath("$.data.answer.images").isArray());

		verify(blockchain).releaseMentoring(threadId, ESCROW_REQUEST_ID);
	}

	/**
	 * <b>지급이 실패해도 답변은 남는다.</b> 멘토가 쓴 글을 버리면 같은 일을 다시 시켜야 한다.
	 * 돈은 영수증이 빈 채로 남고 재전송 스캔({@code RemoteMentoringReleaseReconciler})이 다시 민다.
	 */
	@Test
	void keepsTheAnswerEvenWhenThePayoutFails() throws Exception {
		long threadId = escrowedThread();
		when(blockchain.releaseMentoring(anyLong(), anyLong()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));

		mockMvc.perform(post("/api/mentorings/" + threadId + "/answer")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"마르기 전에 잡습니다\"}")
						.with(authentication(actor(mentorId))).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("ANSWERED"));

		org.assertj.core.api.Assertions.assertThat(
						jdbc.sql("SELECT settle_tx_hash FROM mentoring_threads WHERE id = :id")
								.param("id", threadId).query(String.class).optional().orElse(null))
				.isNull();
	}

	/** 요청자는 답변할 수 없다. 남의 자리다. */
	@Test
	void refusesAnAnswerFromTheAsker() throws Exception {
		long threadId = escrowedThread();

		mockMvc.perform(post("/api/mentorings/" + threadId + "/answer")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"내가 내 질문에 답한다\"}")
						.with(authentication(actor(askerId))).with(csrf()))
				.andExpect(status().isNotFound());

		verify(blockchain, never()).releaseMentoring(anyLong(), anyLong());
	}

	/** 수락은 체인을 안 건드린다. 토큰은 예치된 채로 있다. */
	@Test
	void acceptsWithoutTouchingTheChain() throws Exception {
		long threadId = escrowedThread();

		mockMvc.perform(post("/api/mentorings/" + threadId + "/respond")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"accept\":true}")
						.with(authentication(actor(mentorId))).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("ACCEPTED"));

		verify(blockchain, never()).releaseMentoring(anyLong(), anyLong());
	}

	/** 거절에는 영수증이 필요하다. 없으면 돈은 잠겨 있는데 화면만 「돌려받았다」가 된다. */
	@Test
	void refusesADeclineWithoutAReceipt() throws Exception {
		long threadId = escrowedThread();

		mockMvc.perform(post("/api/mentorings/" + threadId + "/respond")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"accept\":false}")
						.with(authentication(actor(mentorId))).with(csrf()))
				.andExpect(status().isBadRequest());
	}

	// ── 체인에서 끝난 지급·반환 (이슈 11) ─────────────────────

	/**
	 * <b>지급이 체인에서 거절되면 적고 더 조르지 않는다.</b> 전에는 매 분 다시 조회하며 warn 만 남겨
	 * 운영자가 알 길이 로그뿐이었다. 상태(답변됨)는 그대로다 — 멘토링 업무 규칙은 바꾸지 않는다.
	 */
	@Test
	void recordsAReleaseTheChainRejectedAndStopsRetrying() throws Exception {
		long threadId = escrowedThread();
		answer(threadId);
		when(blockchain.releaseMentoring(anyLong(), anyLong())).thenReturn(snapshot("REJECTED"));

		// 커서 방식이라 두 번째 순회는 커서만 처음으로 돌린다. 세 번 돌려야 같은 스레드를 다시 본다
		releaseReconciler.reconcile();
		releaseReconciler.reconcile();
		releaseReconciler.reconcile();

		org.assertj.core.api.Assertions.assertThat(chainFailure(threadId)).isEqualTo("REJECTED");
		org.assertj.core.api.Assertions.assertThat(threadStatus(threadId)).isEqualTo("ANSWERED");
		// 답변 직후 1번 + 첫 재검사 1번. 한 바퀴 돈 뒤에는 더 부르지 않는다
		verify(blockchain, times(2)).releaseMentoring(threadId, ESCROW_REQUEST_ID);
	}

	/** 운영자가 표시를 지우면 다시 확인한다. 체인에서 확정됐다면 이번에는 지급이 기록된다 */
	@Test
	void rechecksAReleaseOnceTheFailureMarkIsCleared() throws Exception {
		long threadId = escrowedThread();
		answer(threadId);
		when(blockchain.releaseMentoring(anyLong(), anyLong())).thenReturn(snapshot("REJECTED"));
		releaseReconciler.reconcile();
		org.assertj.core.api.Assertions.assertThat(chainFailure(threadId)).isEqualTo("REJECTED");

		jdbc.sql("UPDATE mentoring_threads SET chain_failure_status = NULL, chain_failed_at = NULL WHERE id = :id")
				.param("id", threadId).update();
		String settleHash = "0x" + "55".repeat(32);
		when(blockchain.releaseMentoring(anyLong(), anyLong())).thenReturn(new MentoringBlockchainClient.RequestSnapshot(
				"mentoring:x", "MENTORING_RELEASE", "MENTORING_THREAD", "1", "CONFIRMED", false,
				settleHash, null, 1L, 12, java.time.OffsetDateTime.now()));
		// 커서가 방금 이 스레드에 멈춰 있다. 한 바퀴 돌려야 다시 본다
		releaseReconciler.reconcile();
		releaseReconciler.reconcile();

		org.assertj.core.api.Assertions.assertThat(chainFailure(threadId)).isNull();
		org.assertj.core.api.Assertions.assertThat(jdbc.sql("SELECT settle_tx_hash FROM mentoring_threads WHERE id = :id")
				.param("id", threadId).query(String.class).single()).isEqualTo(settleHash);
	}

	/** 결과를 모르는 동안은 계속 확인한다. 풀릴 수 있다 */
	@Test
	void keepsCheckingAnUnknownRelease() throws Exception {
		long threadId = escrowedThread();
		answer(threadId);
		when(blockchain.releaseMentoring(anyLong(), anyLong())).thenReturn(snapshot("UNKNOWN"));

		// 커서 방식이라 두 번째 순회는 커서만 처음으로 돌린다. 세 번 돌려야 같은 스레드를 다시 본다
		releaseReconciler.reconcile();
		releaseReconciler.reconcile();
		releaseReconciler.reconcile();

		org.assertj.core.api.Assertions.assertThat(chainFailure(threadId)).isNull();
		verify(blockchain, times(3)).releaseMentoring(threadId, ESCROW_REQUEST_ID);
	}

	@Test
	void recordsARefundTheChainVoidedAndStopsRetrying() throws Exception {
		long threadId = escrowedThread();
		jdbc.sql("UPDATE mentoring_threads SET expires_at = now() - interval '1 minute' WHERE id = :id")
				.param("id", threadId).update();
		when(blockchain.refundMentoring(anyLong(), anyLong())).thenReturn(snapshot("VOIDED"));

		refundReconciler.reconcile();
		refundReconciler.reconcile();
		refundReconciler.reconcile();

		org.assertj.core.api.Assertions.assertThat(chainFailure(threadId)).isEqualTo("VOIDED");
		org.assertj.core.api.Assertions.assertThat(threadStatus(threadId)).isEqualTo("PENDING");
		verify(blockchain, times(1)).refundMentoring(threadId, ESCROW_REQUEST_ID);
	}

	// ── 거들기 ──────────────────────────────────────────────

	private void answer(long threadId) throws Exception {
		mockMvc.perform(post("/api/mentorings/" + threadId + "/answer")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"text\":\"번짐은 종이가 마르기 전에 잡습니다\"}")
						.with(authentication(actor(mentorId))).with(csrf()))
				.andExpect(status().isOk());
	}

	private String chainFailure(long threadId) {
		return jdbc.sql("SELECT chain_failure_status FROM mentoring_threads WHERE id = :id")
				.param("id", threadId).query(String.class).optional().orElse(null);
	}

	private String threadStatus(long threadId) {
		return jdbc.sql("SELECT status FROM mentoring_threads WHERE id = :id")
				.param("id", threadId).query(String.class).single();
	}

	private static MentoringBlockchainClient.RequestSnapshot snapshot(String status) {
		return new MentoringBlockchainClient.RequestSnapshot("mentoring:x", "MENTORING_RELEASE", "MENTORING_THREAD",
				"1", status, false, null, "E", null, 0, null);
	}

	private MockHttpServletRequestBuilder ask(String txHash) {
		return post("/api/mentorings")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"mentorId":"%d","workId":null,"question":"번짐을 어디서 잡나요","styleId":"%d","txHash":"%s"}
						""".formatted(mentorId, styleTagId, txHash))
				.with(authentication(actor(askerId))).with(csrf());
	}

	private long escrowedThread() throws Exception {
		givenEscrow();
		String body = mockMvc.perform(ask(TX)).andReturn().getResponse().getContentAsString();
		return Long.parseLong(threadIdOf(body));
	}

	/** Blockchain Service 가 체인에서 읽어 준 예치. 금액·화풍은 화면이 아니라 여기서 온다 */
	private void givenEscrow() {
		when(blockchain.verifyMentoringEscrow(anyString(), anyString(), anyString()))
				.thenReturn(new MentoringBlockchainClient.MentoringEscrowSnapshot(
						"CONFIRMED", Long.toString(ESCROW_REQUEST_ID), (int) styleTagId, PRICE, "1800000000"));
	}

	private static String threadIdOf(String body) {
		int at = body.indexOf("\"threadId\":\"");
		return body.substring(at + 12, body.indexOf('"', at + 12));
	}

	private long threadCount() {
		return jdbc.sql("SELECT count(*) FROM mentoring_threads WHERE asker_id = :id")
				.param("id", askerId).query(Long.class).single();
	}

	private long insertUser(String prefix, String wallet, boolean mentor) {
		return jdbc.sql("INSERT INTO users (nickname, wallet_address, is_mentor, mentor_price)"
						+ " VALUES (:n, :w, :m, :p) RETURNING id")
				.param("n", prefix + "-" + UUID.randomUUID().toString().substring(0, 8))
				.param("w", wallet)
				.param("m", mentor)
				.param("p", mentor ? PRICE : null)
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
