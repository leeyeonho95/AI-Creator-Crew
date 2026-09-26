package com.ssafy.aicc.blockchain.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;

/**
 * 스튜디오 소각 영수증 판정.
 *
 * <p><b>여기가 공짜 생성이 열릴 수 있는 자리다.</b> 소각은 사용자 지갑이 보낸 트랜잭션이라
 * 릴레이어 기록에 없다. 「남의 영수증」·「금액이 다른 영수증」·「사유가 다른 영수증」·
 * 「다른 컨트랙트의 로그」·「되돌려진 트랜잭션」을 전부 거절하는지 본다.
 *
 * <p>app 의 {@code StudioSettleApiTests} 에 있던 사례를 옮겼다. 판정은 이제 Blockchain Service 가 하고
 * app 은 결과만 받는다. 같은 영수증 재사용은 app 장부가 막으므로 그쪽 테스트에 남아 있다.
 */
class SpentEventDecoderTest {

	/** 배포된 CrewToken. `03_Chain/contracts/deployments/ssafy.json` */
	private static final String TOKEN = "0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e";
	/* 체인 로그는 대소문자가 섞여 오므로 비교는 대소문자를 안 가린다 - 그래서 OTHER_WALLET 은
	   대문자로 둬서 「대소문자가 달라서 걸러진 것」이 아님을 분명히 한다 */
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

	private final SpentEventDecoder decoder = new SpentEventDecoder();

	@Test
	void acceptsTheOwnersBurnForTheHoldAmount() {
		assertThat(burn(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)))).isTrue();
	}

	/** 남이 태운 영수증으로 내 홀드를 풀 수 없다. */
	@Test
	void rejectsSomeoneElsesBurn() {
		assertThat(burn(receipt(true, log(TOKEN, SPENT_TOPIC, OTHER_WALLET, GENERATE_REASON, HOLD)))).isFalse();
	}

	/** 1 T 만 태우고 3 T 짜리 홀드를 풀 수 없다. */
	@Test
	void rejectsAnUnderpaidBurn() {
		assertThat(burn(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD - 2)))).isFalse();
	}

	/** 다른 사유로 태운 것(프롬프트 열람 등)을 생성 정산에 쓸 수 없다. */
	@Test
	void rejectsABurnForAnotherReason() {
		assertThat(burn(receipt(true, log(TOKEN, SPENT_TOPIC, WALLET, OTHER_REASON, HOLD)))).isFalse();
	}

	/** 다른 컨트랙트가 낸 같은 모양의 로그를 CrewToken 소각으로 볼 수 없다. */
	@Test
	void rejectsALogFromAnotherContract() {
		assertThat(burn(receipt(true,
				log("0x000000000000000000000000000000000000dead", SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD))))
				.isFalse();
	}

	/** 되돌려진 트랜잭션은 소각이 아니다. */
	@Test
	void rejectsARevertedTransaction() {
		assertThat(burn(receipt(false, log(TOKEN, SPENT_TOPIC, WALLET, GENERATE_REASON, HOLD)))).isFalse();
	}

	// ── 거들기 ──────────────────────────────────────────────

	private boolean burn(RpcTransactionReceipt receipt) {
		return decoder.isStudioGenerateBurn(receipt, TOKEN, WALLET, HOLD);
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
}
