package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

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

import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * `GET /api/users/me/wallet` — 토큰 내역(SC-26).
 *
 * <p>원장 표가 없다. 세 출처에서 조립한다 — 가입 보상(`blockchain_requests`),
 * 투표 보상(`play_sessions`), 생성 소비(`studio_generate_jobs`).
 * 그래서 <b>금액이 규칙대로 나오는지</b>가 이 테스트의 핵심이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MyWalletApiTests {

	private static final String CANONICAL = "/api/users/me/wallet";
	private static final String ALIAS = "/api/me/wallet";
	private static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime());

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	private long userId;
	private long otherUserId;
	private String wallet;

	@BeforeEach
	void seed() {
		wallet = "0x" + "%040x".formatted(SEQUENCE.incrementAndGet());
		userId = insertUser(wallet);
		otherUserId = insertUser("0x" + "%040x".formatted(SEQUENCE.incrementAndGet()));
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM mentoring_threads WHERE asker_id IN (:a, :b)"
						+ " OR mentor_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		// 시도가 요청을 FK 로 가리킨다. 요청의 final_attempt_id 를 먼저 끊어야 지워진다.
		jdbc.sql("UPDATE blockchain_requests SET status = 'REQUESTED', final_attempt_id = NULL,"
						+ " completed_at = NULL WHERE reference_id = :wallet")
				.param("wallet", wallet).update();
		jdbc.sql("DELETE FROM blockchain_transaction_attempts WHERE blockchain_request_id IN ("
						+ " SELECT id FROM blockchain_requests WHERE reference_id = :wallet)")
				.param("wallet", wallet).update();
		jdbc.sql("DELETE FROM blockchain_requests WHERE reference_id = :wallet")
				.param("wallet", wallet).update();
		// 멘토링이 두 사용자를 FK 로 가리킨다. 안 지우면 아래 users 삭제가 막힌다.
		jdbc.sql("DELETE FROM mentoring_threads WHERE asker_id IN (:a, :b) OR mentor_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
	}

	/** 아무것도 안 한 사람. 빈 배열이지 404 가 아니다. */
	@Test
	void answersAnEmptyLedger() throws Exception {
		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isArray())
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.earned").value(0))
				.andExpect(jsonPath("$.data.spent").value(0))
				.andExpect(jsonPath("$.data.total").value(0))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(10))
				.andExpect(jsonPath("$.data.walletAddress").value(wallet))
				/* 체인을 안 쓰는 테스트 환경이라 **모른다(null)** 다. 화면을 막지 않는 것이 요점인
				   것은 그대로고, 0(없다)과는 구분한다 — 「잔액 0 T」와 「받은 것 +1,574」가 한
				   화면에 서면 토큰이 사라진 것으로 읽힌다 */
				.andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasKey("balance")))
				.andExpect(jsonPath("$.data.balance").value(org.hamcrest.Matchers.nullValue()));
	}

	/**
	 * 세 출처의 금액 규칙.
	 * 가입 40 · 투표 쌍×2 · 생성은 홀드만큼 음수다.
	 */
	@Test
	void assemblesTheThreeSourcesWithTheRightAmounts() throws Exception {
		signupReward();
		voteSession(5);            // +10
		studioJob(3);              // -3

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(3))
				.andExpect(jsonPath("$.data.earned").value(50))
				// 쓴 것은 양수로 준다. 화면이 「쓴 것 3」으로 읽는다.
				.andExpect(jsonPath("$.data.spent").value(3))
				.andExpect(jsonPath("$.data.items[?(@.reason=='SIGNUP')].amount").value(Matchers.contains(40)))
				.andExpect(jsonPath("$.data.items[?(@.reason=='VOTE_SESSION')].amount").value(Matchers.contains(10)))
				.andExpect(jsonPath("$.data.items[?(@.reason=='STUDIO_GENERATE')].amount").value(Matchers.contains(-3)));
	}

	/*
	 * ── 멘토링 ────────────────────────────────────────────────
	 *
	 * 2026-09-23 피드백. 30 T 를 실제로 보내고 답변까지 받았는데(잔액 131 → 101, 체인
	 * 거래 정상) 내역에 그 줄이 없었다. UNION 에 출처가 넷뿐이었고 멘토링이 아예 빠져
	 * 있었다. 화면(`LedgerReasonSchema`·`WalletPage`)은 진작 준비돼 있어서 필터 칩까지
	 * 떠 있었는데 눌러도 영원히 0건이었다.
	 */

	/** 요청자에게는 <b>쓴 것</b>으로 남는다. 예치 영수증도 같이 간다. */
	@Test
	void showsTheEscrowOnTheAskersLedger() throws Exception {
		String txHash = mentoring(userId, otherUserId, 30, "ANSWERED");

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].reason").value("MENTORING_PAY"))
				.andExpect(jsonPath("$.data.items[0].amount").value(-30))
				.andExpect(jsonPath("$.data.items[0].txHash").value(txHash))
				// 쓴 것은 양수로 준다. 화면이 「쓴 것 30」으로 읽는다.
				.andExpect(jsonPath("$.data.spent").value(30));
	}

	/** 멘토에게는 <b>받은 것</b>으로 남는다. 지급 영수증은 {@code settle_tx_hash} 다. */
	@Test
	void showsThePayoutOnTheMentorsLedger() throws Exception {
		mentoring(otherUserId, userId, 30, "ANSWERED");
		String settleHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		jdbc.sql("UPDATE mentoring_threads SET settle_tx_hash = :txHash WHERE mentor_id = :id")
				.param("txHash", settleHash).param("id", userId).update();

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].reason").value("MENTORING_EARN"))
				.andExpect(jsonPath("$.data.items[0].amount").value(30))
				.andExpect(jsonPath("$.data.items[0].txHash").value(settleHash))
				.andExpect(jsonPath("$.data.earned").value(30));
	}

	/**
	 * <b>답변 전에는 멘토의 수입이 아니다.</b>
	 *
	 * <p>컨트랙트가 {@code release()} 로 실제로 넘길 때 확정된다. 예치만 걸린 건을 수입으로
	 * 적으면 거절·만료됐을 때 받지도 않은 토큰이 내역에 남는다.
	 */
	@Test
	void leavesOutMentoringIncomeUntilItIsAnswered() throws Exception {
		mentoring(otherUserId, userId, 30, "ACCEPTED");

		mockMvc.perform(wallet(userId))
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.earned").value(0));
	}

	/**
	 * <b>돌려받은 예치는 안 싣는다.</b> 이것이 이 변경에서 정한 규칙이다.
	 *
	 * <p>거절되거나 72시간이 지나면 토큰이 돌아온다. 「쓴 것 −30」만 남기면 목록 합계가
	 * 잔액과 어긋난다 — 잔액과 맞는 것이 먼저다.
	 */
	@Test
	void leavesOutEscrowThatCameBack() throws Exception {
		mentoring(userId, otherUserId, 30, "DECLINED");
		mentoring(userId, otherUserId, 20, "EXPIRED");

		mockMvc.perform(wallet(userId))
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.spent").value(0));
	}

	/** 아직 답을 기다리는 건은 <b>나간 상태</b>다. 토큰이 에스크로에 잡혀 있다. */
	@Test
	void countsEscrowThatIsStillWaiting() throws Exception {
		mentoring(userId, otherUserId, 30, "PENDING");

		mockMvc.perform(wallet(userId))
				.andExpect(jsonPath("$.data.items[0].reason").value("MENTORING_PAY"))
				.andExpect(jsonPath("$.data.spent").value(30));
	}

	/** 확정되지 않은 보상은 넣지 않는다. 받지도 않은 토큰이 내역에 뜨면 안 된다. */
	@Test
	void leavesOutRewardsThatAreNotConfirmed() throws Exception {
		jdbc.sql("INSERT INTO blockchain_requests (request_id, request_type, reference_type, reference_id,"
						+ " canonical_payload, payload_hash, status) VALUES (:rid, 'ACCRUED_REWARD', 'WALLET',"
						+ " :wallet, '{}', :hash, 'REQUESTED')")
				.param("rid", "req-" + SEQUENCE.incrementAndGet())
				.param("wallet", wallet)
				.param("hash", "%064x".formatted(SEQUENCE.incrementAndGet()))
				.update();

		mockMvc.perform(wallet(userId))
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.earned").value(0));
	}

	/** 보상 청구가 안 붙은 세션은 지급되지 않은 것이다. */
	@Test
	void leavesOutSessionsWithoutARewardClaim() throws Exception {
		long sessionId = insertSession(4);
		jdbc.sql("UPDATE play_sessions SET reward_claim_id = NULL WHERE id = :id")
				.param("id", sessionId).update();

		mockMvc.perform(wallet(userId)).andExpect(jsonPath("$.data.items").isEmpty());
	}

	/** `reason` 필터. 없는 종류를 고르면 빈 목록이다 — 기능이 아직 없어서다. */
	@Test
	void filtersByReason() throws Exception {
		signupReward();
		studioJob(2);

		mockMvc.perform(wallet(userId).param("reason", "STUDIO_GENERATE"))
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.total").value(1))
				// 위쪽 요약은 필터를 따라가지 않는다. 「생성만 골랐더니 받은 토큰이 0」이 되면 안 된다.
				.andExpect(jsonPath("$.data.earned").value(40));

		mockMvc.perform(wallet(userId).param("reason", "MENTORING_PAY"))
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.total").value(0));
	}

	/** 쪽 나누기. 최신순이고 `total` 은 전체 수다. */
	@Test
	void pagesNewestFirst() throws Exception {
		signupReward();
		voteSession(1);
		studioJob(1);

		mockMvc.perform(wallet(userId).param("size", "2").param("page", "1"))
				.andExpect(jsonPath("$.data.items.length()").value(2))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.size").value(2));

		mockMvc.perform(wallet(userId).param("size", "2").param("page", "2"))
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.page").value(2));
	}

	/** 남의 보상이 섞이면 잔액이 거짓말이 된다. */
	@Test
	void neverMixesInSomeoneElsesLedger() throws Exception {
		signupReward();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, completed_at)"
						+ " VALUES (gen_random_uuid(), :userId, 'sdxl-base', 'x', '', '1:1', 1024, :key,"
						+ " 'SUCCEEDED', 7, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
				.param("userId", otherUserId)
				.param("key", "works/other/" + SEQUENCE.incrementAndGet() + ".png")
				.update();

		mockMvc.perform(wallet(userId))
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.spent").value(0));
	}

	/**
	 * 2026-09-23 피드백. 투표·게임·생성 줄에 {@code NULL} 을 박아 두어서, 지급에
	 * <b>성공한 것까지 전부</b> 화면에 「체인 기록 없음」으로 떴다. 해시는 진작
	 * {@code blockchain_requests} 에 있었고 조인만 안 했을 뿐이다.
	 */
	@Test
	void voteEntryCarriesTheChainHash() throws Exception {
		long sessionId = insertSession(5);
		long claimId = jdbc.sql("SELECT reward_claim_id FROM play_sessions WHERE id = :id")
				.param("id", sessionId).query(Long.class).single();
		String txHash = confirmedRewardRequest("SESSION_REWARD", String.valueOf(claimId));

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].reason").value("VOTE_SESSION"))
				.andExpect(jsonPath("$.data.items[0].txHash").value(txHash));
	}

	/** 아직 안 실린 것은 {@code null} 이 맞다. 그때의 「체인 기록 없음」은 사실이다. */
	@Test
	void voteEntryHasNoHashUntilItLands() throws Exception {
		insertSession(5);

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].reason").value("VOTE_SESSION"))
				.andExpect(jsonPath("$.data.items[0].txHash").value(org.hamcrest.Matchers.nullValue()));
	}

	/** 소각은 사용자가 직접 부르고 해시를 settle 로 보고한다(V21). 컬럼에 바로 있다. */
	@Test
	void studioEntryCarriesTheSettleHash() throws Exception {
		studioJob(3);
		String txHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		jdbc.sql("UPDATE studio_generate_jobs SET settle_tx_hash = :txHash WHERE user_id = :userId")
				.param("txHash", txHash).param("userId", userId).update();

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].reason").value("STUDIO_GENERATE"))
				.andExpect(jsonPath("$.data.items[0].txHash").value(txHash));
	}

	/**
	 * 2026-09-23 피드백. 멘토링으로 30 T 가 오갔는데 내역에 한 줄도 안 남았다.
	 * 화면에는 「멘토링 요청」·「멘토링 답변」 필터 칩이 진작 있어서, 눌러도 영영
	 * 0건인 칩이 둘 떠 있었다.
	 */
	@Test
	void showsMentoringOnBothSides() throws Exception {
		long other = insertUser("0x%040x".formatted(SEQUENCE.incrementAndGet()));
		mentoringThread(userId, other, 30, "ANSWERED");   // 내가 물어본 것
		mentoringThread(other, userId, 20, "ANSWERED");   // 내가 답해준 것

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.reason == 'MENTORING_PAY')].amount")
						.value(org.hamcrest.Matchers.contains(-30)))
				.andExpect(jsonPath("$.data.items[?(@.reason == 'MENTORING_EARN')].amount")
						.value(org.hamcrest.Matchers.contains(20)));
	}

	/** 거절·만료는 돌려받는다. 「썼다」고 적으면 잔액과 어긋난다 */
	@Test
	void leavesOutMentoringThatWasRefunded() throws Exception {
		long other = insertUser("0x%040x".formatted(SEQUENCE.incrementAndGet()));
		mentoringThread(userId, other, 30, "DECLINED");
		mentoringThread(userId, other, 30, "EXPIRED");

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty());
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get(CANONICAL)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(ALIAS)).andExpect(status().isUnauthorized());
	}

	private MockHttpServletRequestBuilder wallet(long actorId) {
		return get(CANONICAL).with(authentication(actor(actorId)));
	}

	/**
	 * 확정된 가입 보상 한 건. `reference_id` 가 지갑 주소인 것이 조립의 열쇠다.
	 *
	 * <p><b>실제 흐름과 같은 순서로 만든다.</b> 요청을 먼저 넣고, 시도를 붙이고, 그 시도를
	 * final_attempt_id 로 가리키며 CONFIRMED 로 올린다 —
	 * ck_blockchain_requests_final_attempt 가 확정에 시도를 요구하고,
	 * 시도는 요청을 FK 로 가리키므로 한 번에 넣을 수 없다.
	 */
	private String signupReward() {
		String requestId = "req-" + SEQUENCE.incrementAndGet();
		long id = jdbc.sql("INSERT INTO blockchain_requests (request_id, request_type, reference_type,"
						+ " reference_id, canonical_payload, payload_hash, status) VALUES (:rid,"
						+ " 'ACCRUED_REWARD', 'WALLET', :wallet, '{}', :hash, 'REQUESTED') RETURNING id")
				.param("rid", requestId)
				.param("wallet", wallet)
				.param("hash", "%064x".formatted(SEQUENCE.incrementAndGet()))
				.query(Long.class).single();
		String txHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		long attemptId = jdbc.sql("INSERT INTO blockchain_transaction_attempts (blockchain_request_id,"
						+ " attempt_no, status, chain_id, tx_hash, confirmed_at) VALUES (:requestId, 1,"
						+ " 'CONFIRMED', 31221, :txHash, CURRENT_TIMESTAMP) RETURNING id")
				.param("requestId", id).param("txHash", txHash)
				.query(Long.class).single();
		jdbc.sql("UPDATE blockchain_requests SET status = 'CONFIRMED', final_attempt_id = :attemptId,"
						+ " completed_at = CURRENT_TIMESTAMP WHERE id = :id")
				.param("attemptId", attemptId).param("id", id).update();
		return txHash;
	}

	/**
	 * 확정된 보상 요청 한 건. {@code reference_id} 가 <b>청구 번호</b>인 것이 조립의 열쇠다
	 * ({@code SessionRewardPayload} 가 {@code String.valueOf(claimId)} 로 넣는다).
	 *
	 * <p>순서는 {@link #signupReward()} 와 같다 — 확정에는 시도가 있어야 하고
	 * 시도는 요청을 FK 로 가리키므로 한 번에 넣을 수 없다.
	 */
	/**
	 * 멘토링 한 건. 예치 영수증을 돌려준다.
	 *
	 * <p>{@code ck_mentoring_answer_paired} 가 {@code answer_text} 와 {@code answered_at} 의
	 * 짝을 강제한다 — 한쪽만 채우면 INSERT 가 튕긴다. {@code ck_mentoring_not_self} 도 있어
	 * 요청자와 멘토가 달라야 한다.
	 */
	private String mentoring(long askerId, long mentorId, int price, String status) {
		String txHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		boolean answered = "ANSWERED".equals(status);
		jdbc.sql("INSERT INTO mentoring_threads (asker_id, mentor_id, style_tag_id, question,"
						+ " price, status, expires_at, answer_text, answered_at, escrow_tx_hash)"
						+ " VALUES (:asker, :mentor,"
						+ " (SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1),"
						+ " '어떻게 고치면 좋을까요', :price, CAST(:status AS varchar),"
						+ " CURRENT_TIMESTAMP + INTERVAL '72 hours',"
						+ " CASE WHEN :answered THEN '이렇게 해보세요' ELSE NULL END,"
						+ " CASE WHEN :answered THEN CURRENT_TIMESTAMP ELSE NULL END, :txHash)")
				.param("asker", askerId)
				.param("mentor", mentorId)
				.param("price", price)
				.param("status", status)
				.param("answered", answered)
				.param("txHash", txHash)
				.update();
		return txHash;
	}

	private String confirmedRewardRequest(String requestType, String referenceId) {
		long id = jdbc.sql("INSERT INTO blockchain_requests (request_id, request_type, reference_type,"
						+ " reference_id, canonical_payload, payload_hash, status) VALUES (:rid,"
						+ " CAST(:type AS varchar), 'REWARD_CLAIM', :ref, '{}', :hash, 'REQUESTED')"
						+ " RETURNING id")
				.param("rid", "req-" + SEQUENCE.incrementAndGet())
				.param("type", requestType)
				.param("ref", referenceId)
				.param("hash", "%064x".formatted(SEQUENCE.incrementAndGet()))
				.query(Long.class).single();
		String txHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		long attemptId = jdbc.sql("INSERT INTO blockchain_transaction_attempts (blockchain_request_id,"
						+ " attempt_no, status, chain_id, tx_hash, confirmed_at) VALUES (:requestId, 1,"
						+ " 'CONFIRMED', 31221, :txHash, CURRENT_TIMESTAMP) RETURNING id")
				.param("requestId", id).param("txHash", txHash)
				.query(Long.class).single();
		jdbc.sql("UPDATE blockchain_requests SET status = 'CONFIRMED', final_attempt_id = :attemptId,"
						+ " completed_at = CURRENT_TIMESTAMP WHERE id = :id")
				.param("attemptId", attemptId).param("id", id).update();
		return txHash;
	}

	private void mentoringThread(long askerId, long mentorId, int price, String status) {
		// ck_mentoring_answer_paired: answer_text 와 answered_at 은 같이 있거나 같이 없어야 한다
		jdbc.sql("INSERT INTO mentoring_threads (asker_id, mentor_id, style_tag_id, question,"
						+ " price, status, asked_at, expires_at, answered_at, answer_text) VALUES"
						+ " (:asker, :mentor, :style, 'x', :price, CAST(:status AS varchar),"
						+ " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + interval '72 hours',"
						+ " CASE WHEN :status = 'ANSWERED' THEN CURRENT_TIMESTAMP END,"
						+ " CASE WHEN :status = 'ANSWERED' THEN 'a' END)")
				.param("asker", askerId)
				.param("mentor", mentorId)
				.param("style", anyStyleTagId())
				.param("price", price)
				.param("status", status)
				.update();
	}

	private void voteSession(int pairs) {
		insertSession(pairs);
	}

	private long insertSession(int pairs) {
		return jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode,"
						+ " target_pairs, completed_pairs, status, reward_claim_id, started_at, finished_at)"
						+ " VALUES (:key, :userId, :style, 'RECOMMENDED', :pairs, :pairs, 'COMPLETED',"
						+ " :claim, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) RETURNING id")
				.param("key", UUID.randomUUID().toString())
				.param("userId", userId)
				.param("style", anyStyleTagId())
				.param("pairs", pairs)
				.param("claim", SEQUENCE.incrementAndGet())
				.query(Long.class).single();
	}

	private void studioJob(int holdAmount) {
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative,"
						+ " aspect, resolution, output_key, status, hold_amount, deadline_at, completed_at)"
						+ " VALUES (gen_random_uuid(), :userId, 'sdxl-base', 'a cat', '', '1:1', 1024, :key,"
						+ " 'SUCCEEDED', :hold, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
				.param("userId", userId)
				.param("key", "works/wallet-test/" + SEQUENCE.incrementAndGet() + ".png")
				.param("hold", holdAmount)
				.update();
	}

	private long anyStyleTagId() {
		return jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1")
				.query(Long.class).single();
	}

	private long insertUser(String walletAddress) {
		return jdbc.sql("INSERT INTO users (nickname, wallet_address) VALUES (:nickname, :wallet)"
						+ " RETURNING id")
				.param("nickname", "지갑-" + UUID.randomUUID().toString().substring(0, 6))
				.param("wallet", walletAddress)
				.query(Long.class).single();
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
