package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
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

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.MentoringReleaseRequest;
import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 멘토링(SC-20 ~ SC-22).
 *
 * <p><b>돈이 실제로 잠겼는지를 서버가 확인해야 한다.</b> 예치는 멘티가 직접 서명하므로 우리
 * 릴레이어 기록에 없다. 영수증 없이 요청을 세우면 <b>토큰이 안 들어왔는데 멘토가 일하게</b>
 * 된다. 그래서 「남이 건 예치」·「엉뚱한 멘토에게 건 예치」·「같은 영수증 재사용」을 막는지 본다.
 *
 * <p>지급은 반대다. 답변이 등록됐다는 것은 오프체인 사실이라 릴레이어가 대신 서명한다.
 * 그래서 답변 때 릴레이어를 실제로 부르는지, 그게 실패해도 <b>답변은 남는지</b>를 본다 —
 * 멘토가 쓴 글을 버리면 같은 일을 다시 시켜야 한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.blockchain.enabled=true",
		"aicc.blockchain.contracts.crew-token-address=0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e",
		"aicc.blockchain.contracts.mentoring-escrow-address=0x8e7f2fd0f78e125f8fc72C90D4291ea9E0DF143b",
		"aicc.blockchain.polling.enabled=false",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.listener.base-url=http://localhost:1",
		"aicc.blockchain.listener.internal-api-key=test",
		"aicc.blockchain.rpc.url=http://localhost:1"
})
@AutoConfigureMockMvc
class MentoringApiTests {

	private static final String ESCROW = "0x8e7f2fd0f78e125f8fc72C90D4291ea9E0DF143b";
	private static final String ASKER_WALLET = "0xaaa0000000000000000000000000000000000001";
	private static final String MENTOR_WALLET = "0xbbb0000000000000000000000000000000000002";
	private static final String STRANGER_WALLET = "0xccc0000000000000000000000000000000000003";
	private static final String TX = "0x" + "33".repeat(32);

	/* 체인에서 뽑아 박아 둔다. 구현과 같은 식으로 계산하면 서명이 틀려도 양쪽이
	   똑같이 틀려서 시험이 통과한다 */
	private static final String REQUESTED_TOPIC =
			"0x7f1a6ec7f234cdaf80e3042ba48d0c19eae99f4f1ecdd0568212aad7757e9f76";

	private static final int PRICE = 190;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ChainRpcClient chainRpcClient;

	@MockitoBean
	private ChainListenerClient chainListenerClient;

	private long askerId;
	private long mentorId;
	private long styleTagId;

	@BeforeEach
	void seed() {
		askerId = insertUser("as", ASKER_WALLET, false);
		mentorId = insertUser("me", MENTOR_WALLET, true);
		styleTagId = jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
		when(chainListenerClient.releaseMentoring(any()))
				.thenReturn(new ListenerSubmissionResponse("0x" + "44".repeat(32), "pending"));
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
		givenEscrow(ASKER_WALLET, MENTOR_WALLET, PRICE);

		mockMvc.perform(ask(TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.threadId").isString())
				// 금액은 체인이 정한다. 화면이 보낸 값이 아니다
				.andExpect(jsonPath("$.data.escrowed").value(PRICE))
				.andExpect(jsonPath("$.data.expiresAt").isString());

		org.assertj.core.api.Assertions.assertThat(threadCount()).isEqualTo(1);
	}

	/** 남이 건 예치로 내 요청을 세울 수 없다. */
	@Test
	void rejectsAnEscrowFromSomeoneElse() throws Exception {
		givenEscrow(STRANGER_WALLET, MENTOR_WALLET, PRICE);
		mockMvc.perform(ask(TX)).andExpect(status().isBadRequest());
		org.assertj.core.api.Assertions.assertThat(threadCount()).isZero();
	}

	/** 엉뚱한 멘토에게 건 예치를 가져다 쓸 수 없다. */
	@Test
	void rejectsAnEscrowForAnotherMentor() throws Exception {
		givenEscrow(ASKER_WALLET, STRANGER_WALLET, PRICE);
		mockMvc.perform(ask(TX)).andExpect(status().isBadRequest());
		org.assertj.core.api.Assertions.assertThat(threadCount()).isZero();
	}

	/** 되돌려진 트랜잭션은 예치가 아니다. */
	@Test
	void rejectsARevertedEscrow() throws Exception {
		when(chainRpcClient.getTransactionReceipt(anyString())).thenReturn(Optional.of(
				new RpcTransactionReceipt(TX, 1L, "0xb", null, false,
						List.of(requestedLog(ASKER_WALLET, MENTOR_WALLET, PRICE)))));
		mockMvc.perform(ask(TX)).andExpect(status().isBadRequest());
	}

	/** 아직 블록에 없으면 <b>409</b> 다. 화면이 같은 해시로 다시 부른다. */
	@Test
	void asksToRetryWhileTheEscrowIsNotMinedYet() throws Exception {
		when(chainRpcClient.getTransactionReceipt(anyString())).thenReturn(Optional.empty());
		mockMvc.perform(ask(TX)).andExpect(status().isConflict());
		org.assertj.core.api.Assertions.assertThat(threadCount()).isZero();
	}

	/** 같은 영수증으로 두 요청을 세울 수 없다. 두 번째는 첫 번째를 그대로 돌려준다. */
	@Test
	void reusesTheSameThreadForTheSameReceipt() throws Exception {
		givenEscrow(ASKER_WALLET, MENTOR_WALLET, PRICE);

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

	/** 답변하면 <b>릴레이어가 지급을 낸다.</b> */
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

		verify(chainListenerClient).releaseMentoring(any(MentoringReleaseRequest.class));
	}

	/**
	 * <b>지급이 실패해도 답변은 남는다.</b> 멘토가 쓴 글을 버리면 같은 일을 다시 시켜야 한다.
	 * 돈은 영수증이 빈 채로 남고 리퍼가 다시 민다.
	 */
	@Test
	void keepsTheAnswerEvenWhenThePayoutFails() throws Exception {
		long threadId = escrowedThread();
		when(chainListenerClient.releaseMentoring(any()))
				.thenThrow(new IllegalStateException("릴레이어가 죽었다"));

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

		verify(chainListenerClient, never()).releaseMentoring(any());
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

		verify(chainListenerClient, never()).releaseMentoring(any());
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

	// ── 거들기 ──────────────────────────────────────────────

	private MockHttpServletRequestBuilder ask(String txHash) {
		return post("/api/mentorings")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"mentorId":"%d","workId":null,"question":"번짐을 어디서 잡나요","styleId":"%d","txHash":"%s"}
						""".formatted(mentorId, styleTagId, txHash))
				.with(authentication(actor(askerId))).with(csrf());
	}

	private long escrowedThread() throws Exception {
		givenEscrow(ASKER_WALLET, MENTOR_WALLET, PRICE);
		String body = mockMvc.perform(ask(TX)).andReturn().getResponse().getContentAsString();
		return Long.parseLong(threadIdOf(body));
	}

	private void givenEscrow(String mentee, String mentor, int price) {
		when(chainRpcClient.getTransactionReceipt(anyString())).thenReturn(Optional.of(
				new RpcTransactionReceipt(TX, 1L, "0xb", null, true,
						List.of(requestedLog(mentee, mentor, price)))));
	}

	/**
	 * {@code Requested(uint256 indexed id, address indexed mentee, address indexed mentor,
	 * uint8 styleId, uint256 amount, uint64 deadline)}
	 */
	private RpcLog requestedLog(String mentee, String mentor, int price) {
		BigInteger wei = BigInteger.valueOf(price).multiply(BigInteger.TEN.pow(18));
		String data = word(BigInteger.valueOf(styleTagId)) + word(wei) + word(BigInteger.valueOf(1_800_000_000L));
		return new RpcLog(
				ESCROW,
				List.of(REQUESTED_TOPIC, word(BigInteger.ONE), padded(mentee), padded(mentor)),
				"0x" + data);
	}

	private static String word(BigInteger value) {
		return String.format("%064x", value);
	}

	private static String padded(String address) {
		return "0x" + "0".repeat(24) + address.substring(2);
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
