package com.ssafy.aicc.blockchain.remote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.ConnectException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * Blockchain Service 응답을 app 의 업무 오류로 바꾸는 규칙.
 *
 * <p>Docker 없이 도는 단위 테스트다. 지키는 것은 하나다 — <b>연결 실패·timeout·5xx 는 전부 503
 * ({@code EXTERNAL_SERVICE_UNAVAILABLE})</b> 이고, 400·409 만 영구 오류로 올린다. 이 구분이 흐려지면
 * 보상 재전송 worker 가 영구 오류를 끝없이 다시 보내거나, 일시 장애를 영구 실패로 적어 보상을 잃는다.
 */
class BlockchainRemoteClientTest {

	private static final String WALLET = "0x1111111111111111111111111111111111111111";

	private MockRestServiceServer server;
	private BlockchainRemoteClient client;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl("http://blockchain-service:8084");
		server = MockRestServiceServer.bindTo(builder).build();
		client = new BlockchainRemoteClient(builder.build());
	}

	// ── 프롬프트 열람권 ──────────────────────────────────────

	@Test
	void readsPromptAccess() {
		server.expect(requestTo("http://blockchain-service:8084/internal/v1/prompt-unlocks/7/access?buyerAddress=" + WALLET))
				.andExpect(method(HttpMethod.GET))
				.andRespond(withSuccess("{\"data\":{\"hasAccess\":true}}", MediaType.APPLICATION_JSON));

		assertThat(client.promptHasAccess(7L, WALLET)).isTrue();
		server.verify();
	}

	@Test
	void turnsARejectedPromptAccessCheckIntoAValidationError() {
		server.expect(requestTo(org.hamcrest.Matchers.containsString("/prompt-unlocks/7/access")))
				.andRespond(withStatus(HttpStatus.BAD_REQUEST));

		assertThatThrownBy(() -> client.promptHasAccess(7L, WALLET))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(CommonErrorCode.VALIDATION_FAILED);
	}

	@Test
	void turnsAnUnreachablePromptAccessCheckInto503() {
		server.expect(requestTo(org.hamcrest.Matchers.containsString("/prompt-unlocks/7/access")))
				.andRespond(withException(new ConnectException("refused")));

		assertUnavailable(() -> client.promptHasAccess(7L, WALLET));
	}

	@Test
	void turnsABrokenPromptAccessBodyInto503() {
		server.expect(requestTo(org.hamcrest.Matchers.containsString("/prompt-unlocks/7/access")))
				.andRespond(withSuccess("{\"data\":null}", MediaType.APPLICATION_JSON));

		assertUnavailable(() -> client.promptHasAccess(7L, WALLET));
	}

	// ── 보상 쓰기 ────────────────────────────────────────────

	@Test
	void sendsTheSessionRewardWithTheInternalHeadersAndReadsTheSnapshot() {
		server.expect(requestTo("http://blockchain-service:8084/internal/v1/rewards/sessions"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Trace-Id", org.hamcrest.Matchers.not(org.hamcrest.Matchers.emptyString())))
				.andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body("""
						{"data":{"requestId":"reward:session:5","type":"SESSION_REWARD","referenceType":"REWARD_CLAIM",
						"referenceId":"5","status":"SUBMITTED","created":true,"txHash":null,"errorCode":null,
						"blockNumber":null,"confirmationCount":0,"completedAt":null}}
						"""));

		assertThat(client.session(5L, 1L, WALLET, 4).status()).isEqualTo("SUBMITTED");
	}

	@Test
	void turnsAnIdempotencyConflictIntoAConflict() {
		server.expect(requestTo(org.hamcrest.Matchers.endsWith("/rewards/sessions")))
				.andRespond(withStatus(HttpStatus.CONFLICT));

		assertThatThrownBy(() -> client.session(5L, 1L, WALLET, 4))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(CommonErrorCode.CONFLICT);
	}

	@Test
	void turnsA5xxRewardResponseInto503() {
		server.expect(requestTo(org.hamcrest.Matchers.endsWith("/rewards/games")))
				.andRespond(withStatus(HttpStatus.BAD_GATEWAY));

		assertUnavailable(() -> client.game(5L, 1L, WALLET, 9));
	}

	/** timeout 도 연결 실패와 같다. 요청이 저장됐을 수 있으니 같은 claimId 로만 다시 보낸다 */
	@Test
	void turnsARewardTimeoutInto503() {
		server.expect(requestTo(org.hamcrest.Matchers.endsWith("/rewards/sessions")))
				.andRespond(withException(new java.net.SocketTimeoutException("read timed out")));

		assertUnavailable(() -> client.session(5L, 1L, WALLET, 4));
	}

	@Test
	void turnsAnUnknownRequestStatusInto503() {
		server.expect(requestTo(org.hamcrest.Matchers.endsWith("/rewards/sessions")))
				.andRespond(withSuccess("""
						{"data":{"requestId":"reward:session:5","type":"SESSION_REWARD","referenceType":"REWARD_CLAIM",
						"referenceId":"5","status":"SOMETHING_NEW","created":false,"confirmationCount":0}}
						""", MediaType.APPLICATION_JSON));

		assertUnavailable(() -> client.session(5L, 1L, WALLET, 4));
	}

	private static void assertUnavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call)
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}
}
