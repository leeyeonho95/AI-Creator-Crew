package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * `GET /api/users/me/wallet` — 토큰 내역(SC-26).
 *
 * <p>원장 표가 없다. 여러 출처에서 조립한다 — 가입 보상(Blockchain Service 요청 조회),
 * 투표·게임 보상(`play_sessions`·`game_sessions`, 해시는 Blockchain Service 배치 조회),
 * 생성 소비(`studio_generate_jobs`), 멘토링, 프롬프트 열람권(`prompt_unlocks`).
 * 그래서 <b>금액이 규칙대로 나오는지</b>가 이 테스트의 핵심이다.
 *
 * <p><b>원격 모드로 본다(MSA 1단계).</b> app 은 Blockchain 소유 표를 SQL 로 읽지 않는다. 가입 보상과
 * 확정 해시는 {@link BlockchainRemoteClient} 목이 Blockchain Service 역할을 한다.
 * 설정은 {@code StudioSettleApiTests} 와 같게 둬서 Spring 컨텍스트를 함께 쓴다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"aicc.blockchain.remote.enabled=true",
		"aicc.blockchain.remote.base-url=http://localhost:1",
		"aicc.blockchain.remote.internal-key=test",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.mentoring-release.enabled=false",
		"aicc.blockchain.mentoring-refund.enabled=false"
})
@AutoConfigureMockMvc
class MyWalletApiTests {

	private static final String CANONICAL = "/api/users/me/wallet";
	private static final String ALIAS = "/api/me/wallet";
	private static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime());

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private BlockchainRemoteClient blockchain;

	/** Blockchain Service 가 확정했다고 답할 보상 거래 해시. requestId → txHash */
	private final Map<String, String> confirmedHashes = new HashMap<>();

	private long userId;
	private long otherUserId;
	private String wallet;

	@BeforeEach
	void seed() {
		wallet = "0x" + "%040x".formatted(SEQUENCE.incrementAndGet());
		userId = insertUser(wallet);
		otherUserId = insertUser("0x" + "%040x".formatted(SEQUENCE.incrementAndGet()));
		when(blockchain.request(anyString())).thenReturn(Optional.empty());
		when(blockchain.confirmedRewardHashes(anyList())).thenAnswer(invocation -> {
			List<String> ids = invocation.getArgument(0);
			Map<String, String> found = new HashMap<>();
			ids.stream().filter(confirmedHashes::containsKey).forEach(id -> found.put(id, confirmedHashes.get(id)));
			return found;
		});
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
		jdbc.sql("DELETE FROM game_sessions WHERE user_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM prompt_unlocks WHERE buyer_id IN (:a, :b) OR seller_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artwork_ratings WHERE artwork_id IN (SELECT id FROM artworks WHERE creator_id IN (:a, :b))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artwork_tags WHERE artwork_id IN (SELECT id FROM artworks WHERE creator_id IN (:a, :b))")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM artworks WHERE creator_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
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
		when(blockchain.request("reward:accrued:" + wallet)).thenReturn(Optional.of(new RequestSnapshot(
				"reward:accrued:" + wallet, "ACCRUED_REWARD", "WALLET", wallet, "SUBMITTED", false,
				"0x" + "%064x".formatted(SEQUENCE.incrementAndGet()), null, null, 0, null)));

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

	/** 제재로 보류됐거나 실패로 닫힌 청구는 받은 토큰으로 보이지 않는다(결정 #33) */
	@Test
	void leavesOutClaimsThatWereWithheldOrFailed() throws Exception {
		long withheld = insertSession(4);
		long failed = insertSession(3);
		jdbc.sql("UPDATE play_sessions SET reward_status = 'WITHHELD_SANCTION' WHERE id = :id").param("id", withheld).update();
		jdbc.sql("UPDATE play_sessions SET reward_status = 'FAILED' WHERE id = :id").param("id", failed).update();

		mockMvc.perform(wallet(userId))
				.andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.earned").value(0));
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
	 * <b>성공한 것까지 전부</b> 화면에 「체인 기록 없음」으로 떴다. 해시는 진작 있었고
	 * 안 가져왔을 뿐이다. 이제 Blockchain Service 의 확정 해시 배치 조회로 붙인다.
	 */
	@Test
	void voteEntryCarriesTheChainHash() throws Exception {
		long sessionId = insertSession(5);
		long claimId = jdbc.sql("SELECT reward_claim_id FROM play_sessions WHERE id = :id")
				.param("id", sessionId).query(Long.class).single();
		String txHash = confirmedReward("reward:session:" + claimId);

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].reason").value("VOTE_SESSION"))
				.andExpect(jsonPath("$.data.items[0].txHash").value(txHash));
	}

	/** 게임 보상도 같은 배치 조회로 해시를 붙인다. 금액은 컬럼 그대로다(난이도 합산값) */
	@Test
	void gameEntryCarriesTheChainHash() throws Exception {
		long claimId = SEQUENCE.incrementAndGet();
		jdbc.sql("INSERT INTO game_sessions (game_key, user_id, kind, total_questions, correct_count,"
						+ " earned_tokens, reward_claim_id, finished_at) VALUES (:key, :userId, 'RATING', 5, 3, 9,"
						+ " :claim, CURRENT_TIMESTAMP)")
				.param("key", UUID.randomUUID().toString()).param("userId", userId).param("claim", claimId)
				.update();
		String txHash = confirmedReward("reward:game:" + claimId);

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].reason").value("GAME"))
				.andExpect(jsonPath("$.data.items[0].amount").value(9))
				.andExpect(jsonPath("$.data.items[0].txHash").value(txHash));
	}

	/**
	 * 프롬프트 열람권. 산 사람은 쓴 것, 판 사람은 받은 것이다. 2026-09-23 dev 병합 때 이 두 갈래에
	 * 열이 하나 빠져 조회 전체가 500 이 났다 — 이 줄들을 싣는 테스트가 없었다.
	 */
	@Test
	void showsPromptPurchasesOnBothSides() throws Exception {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, otherUserId, anyStyleTagId());
		long myArtwork = EvaluationFixtures.insertActiveArtwork(jdbc, userId, anyStyleTagId());
		String boughtHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		promptUnlock(artworkId, userId, otherUserId, 12, boughtHash);   // 내가 산 것
		promptUnlock(myArtwork, otherUserId, userId, 5, null);          // 내가 판 것

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[?(@.reason == 'PROMPT_BUY')].amount").value(Matchers.contains(-12)))
				.andExpect(jsonPath("$.data.items[?(@.reason == 'PROMPT_BUY')].txHash")
						.value(Matchers.contains(boughtHash)))
				.andExpect(jsonPath("$.data.items[?(@.reason == 'PROMPT_SELL')].amount").value(Matchers.contains(5)))
				.andExpect(jsonPath("$.data.earned").value(5))
				.andExpect(jsonPath("$.data.spent").value(12));
	}

	/** 해시 조회만 실패하면 금액은 다 모였으니 누계를 그대로 내고, 해시만 비운 사실을 알린다(결정 #37) */
	@Test
	void keepsTheRunningBalanceWhenOnlyTheHashLookupFails() throws Exception {
		insertSession(5);
		when(blockchain.confirmedRewardHashes(anyList())).thenThrow(new com.ssafy.aicc.common.error.BusinessException(
				com.ssafy.aicc.common.error.CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));

		mockMvc.perform(wallet(userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].balanceAfter").value(10))
				.andExpect(jsonPath("$.data.items[0].txHash").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("CHAIN_HASH")));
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
	 * Blockchain Service 가 확정했다고 답하는 가입 보상 한 건. requestId 가 지갑 주소로 정해진다
	 * ({@code reward:accrued:<소문자 지갑>}) — 이것이 조립의 열쇠다.
	 */
	private String signupReward() {
		String txHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		// 확정 시각은 가장 오래된 것으로 둔다. 쪽 나누기 테스트가 최신순을 본다
		when(blockchain.request("reward:accrued:" + wallet)).thenReturn(Optional.of(new RequestSnapshot(
				"reward:accrued:" + wallet, "ACCRUED_REWARD", "WALLET", wallet, "CONFIRMED", false,
				txHash, null, 1L, 12, OffsetDateTime.now().minusDays(1))));
		return txHash;
	}

	/** Blockchain Service 가 확정했다고 답하는 투표·게임 보상 해시 한 건 */
	private String confirmedReward(String requestId) {
		String txHash = "0x" + "%064x".formatted(SEQUENCE.incrementAndGet());
		confirmedHashes.put(requestId, txHash);
		return txHash;
	}

	private void promptUnlock(long artworkId, long buyerId, long sellerId, int price, String txHash) {
		jdbc.sql("INSERT INTO prompt_unlocks (artwork_id, buyer_id, seller_id, price, tx_hash)"
						+ " VALUES (:artwork, :buyer, :seller, :price, :txHash)")
				.param("artwork", artworkId).param("buyer", buyerId).param("seller", sellerId)
				.param("price", price).param("txHash", txHash)
				.update();
	}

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
