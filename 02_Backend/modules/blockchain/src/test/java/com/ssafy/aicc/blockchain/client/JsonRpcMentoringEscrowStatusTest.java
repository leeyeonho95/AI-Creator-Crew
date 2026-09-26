package com.ssafy.aicc.blockchain.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * {@code MentoringEscrow.requests(id)} 의 상태 칸을 읽는다. getter 는 구조체 칸 여섯 개(mentee, mentor, styleId, amount, deadline,
 * status)를 32바이트 워드로 나란히 준다 — 마지막 워드가 상태다. 모양이 다르면 믿지 않는다(운영 재처리가 이 값으로 돈을 다시 보낸다).
 */
class JsonRpcMentoringEscrowStatusTest {

	private static final String ESCROW = "0x00000000000000000000000000000000000000bb";

	@Test
	void readsTheLastWordAsTheStatus() {
		RestClient.Builder builder = RestClient.builder().baseUrl("http://rpc.test");
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		// selector 0x81d12c58 + 요청 번호 42(0x2a) 를 32바이트로
		server.expect(content().string(org.hamcrest.Matchers.containsString(
						"\"data\":\"0x81d12c58" + "0".repeat(62) + "2a\"")))
				.andRespond(withSuccess(rpc(words(1)), MediaType.APPLICATION_JSON));
		server.expect(content().string(org.hamcrest.Matchers.containsString("eth_call")))
				.andRespond(withSuccess(rpc(words(4)), MediaType.APPLICATION_JSON));
		JsonRpcChainRpcClient client = new JsonRpcChainRpcClient(builder.build());

		assertThat(client.mentoringEscrowStatus(ESCROW, BigInteger.valueOf(42))).isEqualTo(1);
		assertThat(client.mentoringEscrowStatus(ESCROW, BigInteger.valueOf(42))).isEqualTo(4);
		server.verify();
	}

	@Test
	void refusesMalformedResults() {
		RestClient.Builder builder = RestClient.builder().baseUrl("http://rpc.test");
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		// 워드가 모자라다
		server.expect(content().string(org.hamcrest.Matchers.containsString("eth_call")))
				.andRespond(withSuccess(rpc("0x" + "0".repeat(64)), MediaType.APPLICATION_JSON));
		// 상태 칸이 enum 범위(0~4)를 넘는다
		server.expect(content().string(org.hamcrest.Matchers.containsString("eth_call")))
				.andRespond(withSuccess(rpc(words(9)), MediaType.APPLICATION_JSON));
		JsonRpcChainRpcClient client = new JsonRpcChainRpcClient(builder.build());

		assertThatThrownBy(() -> client.mentoringEscrowStatus(ESCROW, BigInteger.ONE))
				.isInstanceOf(ChainRpcException.class);
		assertThatThrownBy(() -> client.mentoringEscrowStatus(ESCROW, BigInteger.ONE))
				.isInstanceOf(ChainRpcException.class);
		assertThatThrownBy(() -> client.mentoringEscrowStatus(ESCROW, BigInteger.ZERO))
				.isInstanceOf(ChainRpcException.class);
	}

	private static String words(int status) {
		StringBuilder result = new StringBuilder("0x");
		for (int i = 0; i < 5; i++) {
			result.append(String.format("%064x", i + 10));
		}
		return result.append(String.format("%064x", status)).toString();
	}

	private static String rpc(String result) {
		return "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"" + result + "\"}";
	}
}
