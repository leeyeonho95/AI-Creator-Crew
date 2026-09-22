package com.ssafy.aicc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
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

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.identity.domain.UserRole;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * `POST /api/studio/jobs/{id}/settle` — 소각 정산.
 *
 * <p><b>여기가 공짜 생성이 열릴 수 있는 자리다.</b> 소각은 사용자 지갑이 보낸 트랜잭션이라
 * 우리 릴레이어 기록에 없다. 해시만 받고 홀드를 풀어주면 아무 해시나 보내 무한히 만들 수
 * 있다. 그래서 「남의 영수증」·「금액이 다른 영수증」·「사유가 다른 영수증」·「같은 영수증
 * 재사용」 넷을 전부 막는지 본다.
 *
 * <p>영수증이 아직 없으면 <b>오류가 아니라 PENDING</b> 이다. 사용자는 이미 서명을 마쳤고
 * 그림도 받았으므로, 거기서 실패를 띄우면 다 끝난 일을 실패로 보여주게 된다.
 */
@Import(TestcontainersConfiguration.class)
/* 체인을 켜야 영수증 확인 경로가 산다. 끄면 서비스가 「지금은 확인할 수 없습니다」(503)로
   빠져 정작 보려던 검증을 하나도 못 본다. RPC 는 아래에서 목으로 바꾸므로 주소는 안 쓰인다.
   토큰 주소는 실제 배포값을 넣는다 - 로그의 address 와 맞춰봐야 하기 때문이다.
   플래그를 고정하는 이유는 PlayFinishApiTests 와 같다: 셸에 .env 값이 남은 기계에서만
   결과가 달라지는 것을 막는다 */
@SpringBootTest(properties = {
		"aicc.blockchain.enabled=true",
		"aicc.blockchain.contracts.crew-token-address=0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e",
		"aicc.blockchain.polling.enabled=false",
		"aicc.blockchain.work-registration.enabled=false",
		// 켜면 리스너·RPC 빈까지 딸려 온다. 정산은 둘 다 안 쓰므로 뜨기만 하면 된다
		"aicc.blockchain.listener.base-url=http://localhost:1",
		"aicc.blockchain.listener.internal-api-key=test",
		"aicc.blockchain.rpc.url=http://localhost:1"
})
@AutoConfigureMockMvc
class StudioSettleApiTests {

	/** 배포된 CrewToken. `03_Chain/contracts/deployments/ssafy.json` */
	private static final String TOKEN = "0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e";
	/* DB 는 소문자만 받는다(ck_users_wallet_address_format). 체인 로그는 대소문자가
	   섞여 오므로 비교는 대소문자를 안 가린다 - 그래서 OTHER_WALLET 은 대문자로 둬서
	   「대소문자가 달라서 걸러진 것」이 아님을 분명히 한다 */
	private static final String WALLET = "0xabc0000000000000000000000000000000000001";
	private static final String OTHER_WALLET = "0xDeF0000000000000000000000000000000000002";
	private static final String TX = "0x" + "11".repeat(32);

	/* **값을 코드로 계산하지 않고 박아둔다.** 구현과 같은 식으로 계산하면 서명이 틀려도
	   양쪽이 똑같이 틀려서 시험이 통과한다. 여기 값은 체인 쪽에서 뽑은 것이고
	   (`keccak256(toUtf8Bytes(...))`), 이게 곧 컨트랙트와의 계약이다 */
	private static final String SPENT_TOPIC =
			"0x4c683f330d2ca755ceb75c73df7ba4dbd16832cc3194e1ab9104b1ef50cfcfe0";
	private static final String GENERATE_REASON =
			"0xa6684b9296befc89dc8f19f5068b8b62918ae71f385c8e3414500f0a357961de";
	/** 프롬프트 열람 사유. 생성 정산에 쓰이면 안 된다 */
	private static final String OTHER_REASON =
			"0xf23d30d39b5e78337fa427d4d04d0e25bc05eaf614db3e9d724d6ec4da24757d";

	private static final int HOLD = 3;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcClient jdbc;

	@MockitoBean
	private ChainRpcClient chainRpcClient;

	private long userId;
	private String jobId;

	@BeforeEach
	void seed() {
		userId = jdbc.sql("INSERT INTO users (nickname, wallet_address) VALUES (:n, :w) RETURNING id")
				// 닉네임은 2~12자다(ck_users_nickname_length)
				.param("n", "st-" + UUID.randomUUID().toString().substring(0, 8))
				.param("w", WALLET)
				.query(Long.class).single();
		jobId = insertSucceededJob();
		/* 정산 응답에 「쓸 수 있는 금액」이 실린다. 목이 null 을 주면 거기서 터지므로
		   잔액도 같이 세워둔다 - 10 T 를 들고 있는 사람이다 */
		when(chainRpcClient.tokenBalanceOf(anyString(), anyString()))
				.thenReturn(BigInteger.TEN.multiply(BigInteger.TEN.pow(18)));
	}

	@AfterEach
	void cleanUp() {
		jdbc.sql("DELETE FROM studio_generate_jobs WHERE user_id = :id").param("id", userId).update();
		jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update();
	}

	@Test
	void closesTheLedgerWhenTheReceiptMatches() throws Exception {
		givenReceipt(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)));

		mockMvc.perform(settle(jobId, TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));

		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isEqualTo(TX);
	}

	/** 영수증이 아직 없다. 실패가 아니라 기다리는 중이다 — 장부는 안 닫는다. */
	@Test
	void answersPendingWhileTheReceiptIsNotMinedYet() throws Exception {
		when(chainRpcClient.getTransactionReceipt(anyString())).thenReturn(Optional.empty());

		mockMvc.perform(settle(jobId, TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("PENDING"));

		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isNull();
	}

	/** 남이 태운 영수증으로 내 홀드를 풀 수 없다. */
	@Test
	void rejectsSomeoneElsesBurn() throws Exception {
		givenReceipt(receipt(true, log(TOKEN, SPENT_TOPIC, OTHER_WALLET, GENERATE_REASON, HOLD)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isBadRequest());
		org.assertj.core.api.Assertions.assertThat(settledTxHash(jobId)).isNull();
	}

	/** 1 T 만 태우고 3 T 짜리 홀드를 풀 수 없다. */
	@Test
	void rejectsAnUnderpaidBurn() throws Exception {
		givenReceipt(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD - 2)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isBadRequest());
	}

	/** 다른 사유로 태운 것(프롬프트 열람 등)을 생성 정산에 쓸 수 없다. */
	@Test
	void rejectsABurnForAnotherReason() throws Exception {
		givenReceipt(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, OTHER_REASON, HOLD)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isBadRequest());
	}

	/** 다른 컨트랙트가 낸 같은 모양의 로그를 CrewToken 소각으로 볼 수 없다. */
	@Test
	void rejectsALogFromAnotherContract() throws Exception {
		givenReceipt(receipt(true,
				log("0x000000000000000000000000000000000000dead", SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isBadRequest());
	}

	/** 되돌려진 트랜잭션은 소각이 아니다. */
	@Test
	void rejectsARevertedTransaction() throws Exception {
		givenReceipt(receipt(false, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isBadRequest());
	}

	/**
	 * <b>같은 영수증으로 두 잡을 닫을 수 없다.</b> 소각은 한 번인데 홀드가 둘 풀리면
	 * 한 장을 공짜로 만든 것이 된다.
	 */
	@Test
	void refusesToReuseOneReceiptForTwoJobs() throws Exception {
		givenReceipt(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isOk());

		String second = insertSucceededJob();
		mockMvc.perform(settle(second, TX))
				.andExpect(result -> org.assertj.core.api.Assertions
						.assertThat(result.getResponse().getStatus()).isNotEqualTo(200));
		org.assertj.core.api.Assertions.assertThat(settledTxHash(second)).isNull();
	}

	/** 같은 잡을 같은 해시로 두 번 불러도 같은 답이다. 화면이 재시도하는 자리다. */
	@Test
	void isIdempotentForTheSameJobAndHash() throws Exception {
		givenReceipt(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)));
		mockMvc.perform(settle(jobId, TX)).andExpect(status().isOk());
		mockMvc.perform(settle(jobId, TX))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("CONFIRMED"));
	}

	/** 남의 잡은 <b>404</b> 다. 403 을 주면 그 jobId 가 있다는 사실이 새어 나간다. */
	@Test
	void hidesSomeoneElsesJob() throws Exception {
		long other = jdbc.sql("INSERT INTO users (nickname) VALUES ('st-other') RETURNING id")
				.query(Long.class).single();
		try {
			mockMvc.perform(post("/api/studio/jobs/" + jobId + "/settle")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"txHash\":\"" + TX + "\"}")
							.with(authentication(actor(other))).with(csrf()))
					.andExpect(status().isNotFound());
		} finally {
			jdbc.sql("DELETE FROM users WHERE id = :id").param("id", other).update();
		}
	}

	@Test
	void rejectsAMalformedHashBeforeTouchingTheChain() throws Exception {
		mockMvc.perform(post("/api/studio/jobs/" + jobId + "/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"txHash\":\"not-a-hash\"}")
						.with(authentication(actor(userId))).with(csrf()))
				.andExpect(status().isBadRequest());
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(post("/api/studio/jobs/" + jobId + "/settle")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"txHash\":\"" + TX + "\"}").with(csrf()))
				.andExpect(status().isUnauthorized());
	}

	// ── 거들기 ──────────────────────────────────────────────

	private void givenReceipt(RpcTransactionReceipt receipt) {
		when(chainRpcClient.getTransactionReceipt(anyString())).thenReturn(Optional.of(receipt));
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder settle(
			String job, String txHash) {
		return post("/api/studio/jobs/" + job + "/settle")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"txHash\":\"" + txHash + "\"}")
				.with(authentication(actor(userId))).with(csrf());
	}

	private static RpcTransactionReceipt receipt(boolean successful, RpcLog... logs) {
		return new RpcTransactionReceipt(TX, 1L, "0xblock", null, successful, List.of(logs));
	}

	/** {@code Spent(address indexed from, uint256 amount, bytes32 indexed reason)} */
	private static RpcLog log(String address, String signature, String from, String reason, int tokens) {
		BigInteger wei = BigInteger.valueOf(tokens).multiply(BigInteger.TEN.pow(18));
		return new RpcLog(
				address,
				List.of(signature, padded(from), reason),
				"0x" + String.format("%064x", wei));
	}

	/** indexed address 는 32바이트로 왼쪽을 0 으로 채운다. */
	private static String padded(String address) {
		return "0x" + "0".repeat(24) + address.substring(2);
	}

	private String settledTxHash(String requestId) {
		return jdbc.sql("SELECT settle_tx_hash FROM studio_generate_jobs WHERE request_id = :id::uuid")
				.param("id", requestId).query(String.class).optional().orElse(null);
	}

	private String insertSucceededJob() {
		String requestId = UUID.randomUUID().toString();
		jdbc.sql("INSERT INTO studio_generate_jobs (request_id, user_id, model_id, prompt, aspect,"
						+ " resolution, output_key, hold_amount, status, deadline_at, created_at, completed_at)"
						+ " VALUES (:rid::uuid, :uid, 'sdxl-base', '등대', '1:1', 1024, :key, :hold, 'SUCCEEDED',"
						+ " CURRENT_TIMESTAMP + interval '90 seconds', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
				.param("rid", requestId).param("uid", userId)
				.param("key", "studio/" + requestId + ".png")
				.param("hold", HOLD)
				.update();
		return requestId;
	}

	private UsernamePasswordAuthenticationToken actor(long id) {
		TokenSubject subject = new TokenSubject(id, UserRole.USER, UserStatus.ACTIVE);
		return new UsernamePasswordAuthenticationToken(
				subject, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
	}
}
