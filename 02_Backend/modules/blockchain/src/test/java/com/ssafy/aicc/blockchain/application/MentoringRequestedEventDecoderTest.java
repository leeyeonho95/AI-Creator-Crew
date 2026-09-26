package com.ssafy.aicc.blockchain.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;

/**
 * 멘토링 예치 영수증 판정.
 *
 * <p><b>돈이 실제로 잠겼는지를 서버가 확인해야 한다.</b> 예치는 멘티가 직접 서명하므로 릴레이어
 * 기록에 없다. 「남이 건 예치」·「엉뚱한 멘토에게 건 예치」·「되돌려진 트랜잭션」을 막는지 본다.
 *
 * <p>app 의 {@code MentoringApiTests} 에 있던 사례를 옮겼다. 판정은 이제 Blockchain Service 가 한다.
 */
class MentoringRequestedEventDecoderTest {

	private static final String ESCROW = "0x8e7f2fd0f78e125f8fc72C90D4291ea9E0DF143b";
	private static final String ASKER_WALLET = "0xaaa0000000000000000000000000000000000001";
	private static final String MENTOR_WALLET = "0xbbb0000000000000000000000000000000000002";
	private static final String STRANGER_WALLET = "0xccc0000000000000000000000000000000000003";
	private static final String TX = "0x" + "33".repeat(32);

	/* 체인에서 뽑아 박아 둔다. 구현과 같은 식으로 계산하면 서명이 틀려도 양쪽이
	   똑같이 틀려서 시험이 통과한다 */
	private static final String REQUESTED_TOPIC =
			"0x7f1a6ec7f234cdaf80e3042ba48d0c19eae99f4f1ecdd0568212aad7757e9f76";

	private static final int STYLE_ID = 4;
	private static final int PRICE = 190;
	private static final long DEADLINE = 1_800_000_000L;

	private final MentoringRequestedEventDecoder decoder = new MentoringRequestedEventDecoder();

	@Test
	void readsTheEscrowFromTheChainNotFromTheScreen() {
		var escrowed = decode(receipt(true, requestedLog(ASKER_WALLET, MENTOR_WALLET, PRICE)));

		assertThat(escrowed).hasValueSatisfying(event -> {
			assertThat(event.requestId()).isEqualTo(BigInteger.ONE);
			assertThat(event.styleId()).isEqualTo(STYLE_ID);
			assertThat(event.price()).isEqualTo(PRICE);
			assertThat(event.deadline()).isEqualTo(DEADLINE);
		});
	}

	/** 남이 건 예치로 내 요청을 세울 수 없다. */
	@Test
	void rejectsAnEscrowFromSomeoneElse() {
		assertThat(decode(receipt(true, requestedLog(STRANGER_WALLET, MENTOR_WALLET, PRICE)))).isEmpty();
	}

	/** 엉뚱한 멘토에게 건 예치를 가져다 쓸 수 없다. */
	@Test
	void rejectsAnEscrowForAnotherMentor() {
		assertThat(decode(receipt(true, requestedLog(ASKER_WALLET, STRANGER_WALLET, PRICE)))).isEmpty();
	}

	/** 되돌려진 트랜잭션은 예치가 아니다. */
	@Test
	void rejectsARevertedEscrow() {
		assertThat(decode(receipt(false, requestedLog(ASKER_WALLET, MENTOR_WALLET, PRICE)))).isEmpty();
	}

	// ── 거들기 ──────────────────────────────────────────────

	private java.util.Optional<MentoringRequestedEventDecoder.Escrowed> decode(RpcTransactionReceipt receipt) {
		return decoder.decode(receipt, ESCROW, ASKER_WALLET, MENTOR_WALLET);
	}

	private static RpcTransactionReceipt receipt(boolean successful, RpcLog... logs) {
		return new RpcTransactionReceipt(TX, 1L, "0xb", null, successful, List.of(logs));
	}

	/**
	 * {@code Requested(uint256 indexed id, address indexed mentee, address indexed mentor,
	 * uint8 styleId, uint256 amount, uint64 deadline)}
	 */
	private static RpcLog requestedLog(String mentee, String mentor, int price) {
		BigInteger wei = BigInteger.valueOf(price).multiply(BigInteger.TEN.pow(18));
		String data = word(BigInteger.valueOf(STYLE_ID)) + word(wei) + word(BigInteger.valueOf(DEADLINE));
		return new RpcLog(
				ESCROW,
				List.of(REQUESTED_TOPIC, "0x" + word(BigInteger.ONE), padded(mentee), padded(mentor)),
				"0x" + data);
	}

	private static String word(BigInteger value) {
		return String.format("%064x", value);
	}

	private static String padded(String address) {
		return "0x" + "0".repeat(24) + address.substring(2);
	}
}
