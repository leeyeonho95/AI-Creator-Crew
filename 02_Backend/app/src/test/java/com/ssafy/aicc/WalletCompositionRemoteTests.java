package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ServerSocket;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 토큰 내역의 서버 측 조립(결정 #37)을 실제 HTTP 로 확인한다. app 이 Evaluation·Artwork·Mentoring 조각 API 를 함께 열고 자기 자신을
 * 부른다.
 * Studio 주소는 일부러 닫힌 포트로 둬서 "한 조각이 응답하지 않을 때"를 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"AICC_SERVICE_INTERNAL_KEY=wallet-key",
		"aicc.evaluation.wallet-entries.internal.enabled=true",
		"aicc.composition.internal.enabled=true",
		"aicc.composition.remote.enabled=true",
		"aicc.composition.remote.internal-key=wallet-key",
		"aicc.composition.remote.studio-base-url=http://127.0.0.1:1",
		// 현재 사용자도 Identity 내부 API 로 읽는다(6단계 정책 1)
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=wallet-key",
		"aicc.identity.remote.enabled=true",
		"aicc.identity.remote.internal-key=wallet-key",
		"aicc.blockchain.remote.enabled=true",
		"aicc.blockchain.remote.base-url=http://localhost:1",
		"aicc.blockchain.remote.internal-key=test",
		"aicc.blockchain.work-registration.enabled=false",
		"aicc.blockchain.mentoring-release.enabled=false",
		"aicc.blockchain.mentoring-refund.enabled=false"
})
@AutoConfigureMockMvc
class WalletCompositionRemoteTests {

	private static final int PORT = freePort();
	private static final AtomicLong SEQUENCE = new AtomicLong(System.nanoTime());

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		String self = "http://127.0.0.1:" + PORT;
		registry.add("server.port", () -> PORT);
		registry.add("aicc.composition.remote.identity-base-url", () -> self);
		registry.add("aicc.composition.remote.artwork-base-url", () -> self);
		registry.add("aicc.composition.remote.evaluation-base-url", () -> self);
		registry.add("aicc.composition.remote.mentoring-base-url", () -> self);
		registry.add("aicc.identity.remote.base-url", () -> self);
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private BlockchainRemoteClient blockchain;

	private long userId;
	private long otherUserId;

	@BeforeEach
	void seed() {
		userId = insertUser();
		otherUserId = insertUser();
		when(blockchain.request(anyString())).thenReturn(Optional.empty());
		when(blockchain.confirmedRewardHashes(anyList())).thenReturn(Map.of());
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id IN (:a, :b)").param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM play_sessions WHERE user_id IN (:a, :b)").param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM prompt_unlocks WHERE buyer_id IN (:a, :b) OR seller_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM mentoring_threads WHERE asker_id IN (:a, :b) OR mentor_id IN (:a, :b)")
				.param("a", userId).param("b", otherUserId).update();
		jdbc.sql("DELETE FROM users WHERE id IN (:a, :b)").param("a", userId).param("b", otherUserId).update();
	}

	/** 조각을 주인 서비스 API 로 받아 시간순으로 합친다. 응답하지 않은 Studio 는 빼고 보여 주며 누계를 내지 않는다 */
	@Test
	void composesSlicesAndShowsTheRestWhenOneSourceIsDown() throws Exception {
		insertSession(5, "2026-09-01T00:00:00Z");                  // +10
		promptUnlock(userId, otherUserId, 12, "2026-09-02T00:00:00Z"); // -12
		mentoringPay(30, "2026-09-03T00:00:00Z");                   // -30
		studioJob(3);                                               // Studio 가 응답하지 않아 빠진다

		mockMvc.perform(wallet())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[*].reason").value(Matchers.contains("MENTORING_PAY", "PROMPT_BUY",
						"VOTE_SESSION")))
				.andExpect(jsonPath("$.data.earned").value(10))
				.andExpect(jsonPath("$.data.spent").value(42))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("STUDIO_GENERATE")))
				.andExpect(jsonPath("$.data.items[0].balanceAfter").value(0));

		// 쪽 경계에서 줄이 겹치거나 빠지지 않는다
		mockMvc.perform(wallet().param("size", "2").param("page", "2"))
				.andExpect(jsonPath("$.data.items[*].reason").value(Matchers.contains("VOTE_SESSION")));
	}

	/** 필터가 걸린 사유의 주인이 응답하지 않으면 503, 다른 사유를 고르면 그 조각만으로 답한다 */
	@Test
	void failsOnlyWhenTheFilteredSourceIsDown() throws Exception {
		insertSession(2, "2026-09-01T00:00:00Z");

		mockMvc.perform(wallet().param("reason", "STUDIO_GENERATE"))
				.andExpect(status().isServiceUnavailable());
		mockMvc.perform(wallet().param("reason", "VOTE_SESSION"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.items[0].amount").value(4))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("STUDIO_GENERATE")));
	}

	/** 해시 배치 조회가 실패하면 해시만 비우고 CHAIN_HASH 를 적는다. Studio 가 빠져 있으니 누계는 여전히 내지 않는다 */
	@Test
	void leavesHashesEmptyWhenTheChainIsDown() throws Exception {
		insertSession(1, "2026-09-01T00:00:00Z");
		when(blockchain.confirmedRewardHashes(anyList()))
				.thenThrow(new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE));

		mockMvc.perform(wallet())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].txHash").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.data.unavailable").value(Matchers.contains("CHAIN_HASH", "STUDIO_GENERATE")));
	}

	/** 조각 API 는 키가 맞아야 하고 자기 사유만 받는다. 1000 줄 넘는 쪽은 400 */
	@Test
	void guardsTheSliceApis() throws Exception {
		mockMvc.perform(get("/internal/v1/users/{id}/artwork-wallet-entries", userId).header("X-Internal-Api-Key", "x"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/internal/v1/users/{id}/artwork-wallet-entries", userId)
						.header("X-Internal-Api-Key", "wallet-key").param("reason", "GAME"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get("/internal/v1/users/{id}/evaluation-wallet-entries", userId)
						.header("X-Internal-Api-Key", "wallet-key").param("limit", "1001"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(wallet().param("size", "50").param("page", "21"))
				.andExpect(status().isBadRequest());
	}

	private MockHttpServletRequestBuilder wallet() {
		TokenSubject subject = new TokenSubject(userId, UserRole.USER, UserStatus.ACTIVE);
		return get("/api/users/me/wallet").with(authentication(new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")))));
	}

	private void insertSession(int pairs, String at) {
		jdbc.sql("INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode, target_pairs, completed_pairs,"
						+ " status, reward_claim_id, started_at, finished_at) VALUES (:key, :userId, :style, 'RECOMMENDED',"
						+ " :pairs, :pairs, 'COMPLETED', :claim, CAST(:at AS timestamptz), CAST(:at AS timestamptz))")
				.param("key", UUID.randomUUID().toString()).param("userId", userId).param("style", anyStyleTagId())
				.param("pairs", pairs).param("claim", SEQUENCE.incrementAndGet()).param("at", at)
				.update();
	}

	private void promptUnlock(long buyerId, long sellerId, int price, String at) {
		long artworkId = EvaluationFixtures.insertActiveArtwork(jdbc, sellerId, anyStyleTagId());
		jdbc.sql("INSERT INTO prompt_unlocks (artwork_id, buyer_id, seller_id, price, created_at)"
						+ " VALUES (:artwork, :buyer, :seller, :price, CAST(:at AS timestamptz))")
				.param("artwork", artworkId).param("buyer", buyerId).param("seller", sellerId).param("price", price)
				.param("at", at).update();
	}

	private void mentoringPay(int price, String at) {
		jdbc.sql("INSERT INTO mentoring_threads (asker_id, mentor_id, style_tag_id, question, price, status, asked_at,"
						+ " expires_at) VALUES (:asker, :mentor, :style, 'x', :price, 'PENDING', CAST(:at AS timestamptz),"
						+ " CAST(:at AS timestamptz) + interval '72 hours')")
				.param("asker", userId).param("mentor", otherUserId).param("style", anyStyleTagId())
				.param("price", price).param("at", at).update();
	}

	private void studioJob(int hold) {
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, negative, aspect, resolution,"
						+ " output_key, status, hold_amount, deadline_at, completed_at) VALUES (gen_random_uuid(), :userId,"
						+ " 'sdxl-base', 'a cat', '', '1:1', 1024, :key, 'SUCCEEDED', :hold, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
				.param("userId", userId).param("key", "works/wallet-remote/" + SEQUENCE.incrementAndGet() + ".png")
				.param("hold", hold).update();
	}

	private long anyStyleTagId() {
		return jdbc.sql("SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1").query(Long.class).single();
	}

	private long insertUser() {
		return jdbc.sql("INSERT INTO users (nickname, wallet_address) VALUES (:nickname, :wallet) RETURNING id")
				.param("nickname", "조립-" + UUID.randomUUID().toString().substring(0, 6))
				.param("wallet", "0x%040x".formatted(SEQUENCE.incrementAndGet()))
				.query(Long.class).single();
	}

	private static int freePort() {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
