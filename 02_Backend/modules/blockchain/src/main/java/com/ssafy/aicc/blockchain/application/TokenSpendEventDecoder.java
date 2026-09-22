package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.bouncycastle.jcajce.provider.digest.Keccak;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;

/**
 * {@code CrewToken.Spent} 영수증 해석. 스튜디오 생성 정산이 쓴다.
 *
 * <pre>
 * event Spent(address indexed from, uint256 amount, bytes32 indexed reason);
 * </pre>
 *
 * <p>{@link WorkRegistrationEventDecoder} 와 같은 모양이되 <b>던지지 않고 비워 돌려준다.</b>
 * 저쪽은 우리가 보낸 트랜잭션을 확인하는 것이라 안 맞으면 버그지만, 이쪽은 <b>사용자가 준
 * 해시</b>다. 엉뚱한 값이 오는 것은 정상 경로이고, 그때 화면에 500 이 아니라 「맞지 않는
 * 트랜잭션」을 알려줘야 한다.
 *
 * <p>{@code amount} 는 indexed 가 아니라 data 에 있다. topics 는 셋이다 —
 * [0] 시그니처 · [1] from · [2] reason.
 */
@Component
public class TokenSpendEventDecoder {

	private static final String EVENT_SIGNATURE = "Spent(address,uint256,bytes32)";
	private static final String EVENT_TOPIC = topicOf(EVENT_SIGNATURE);

	/**
	 * {@code spend()} 가 받는 유일한 reason (`CrewToken.sol:31`).
	 *
	 * <p>컨트랙트가 다른 값을 거부하지만 여기서도 본다. 한쪽만 믿으면 컨트랙트가 바뀔 때
	 * 조용히 새는 자리가 된다.
	 */
	private static final String STUDIO_REASON = topicOf("AI_STUDIO_GENERATE");

	/**
	 * 영수증에서 이 지갑이 낸 소각을 찾는다.
	 *
	 * @param tokenAddress {@code CONTRACT_TOKEN_ADDRESS}. 다른 컨트랙트의 로그는 안 본다
	 * @param spenderAddress 정산하려는 사용자의 지갑. <b>남의 소각을 자기 것으로 쓰지 못하게</b> 한다
	 * @return 소각량(최소 단위). 맞는 로그가 없으면 비어 있다
	 */
	public Optional<BigInteger> findSpentAmount(
			RpcTransactionReceipt receipt, String tokenAddress, String spenderAddress) {
		if (receipt == null || receipt.logs() == null
				|| tokenAddress == null || spenderAddress == null) {
			return Optional.empty();
		}
		List<RpcLog> matching = receipt.logs().stream()
				.filter(log -> tokenAddress.equalsIgnoreCase(log.address()))
				.filter(log -> log.topics() != null && log.topics().size() == 3)
				.filter(log -> EVENT_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.filter(log -> STUDIO_REASON.equalsIgnoreCase(log.topics().get(2)))
				.filter(log -> spenderAddress.equalsIgnoreCase(indexedAddress(log.topics().get(1))))
				.toList();
		if (matching.isEmpty()) {
			return Optional.empty();
		}
		// 한 트랜잭션에서 여러 번 태웠으면 합친다. 나눠 태우고 각각을 다른 잡에 쓰는 것은
		// 유니크 인덱스(uk_studio_generate_jobs_settle_tx)가 막는다 — 해시는 하나뿐이다.
		return matching.stream()
				.map(log -> word(log.data()))
				.filter(java.util.Objects::nonNull)
				.reduce(BigInteger::add);
	}

	private static String topicOf(String text) {
		return "0x" + HexFormat.of().formatHex(
				new Keccak.Digest256().digest(text.getBytes(StandardCharsets.UTF_8)));
	}

	/** data 는 32바이트 한 칸이다. 모양이 아니면 null — 부르는 쪽이 걸러낸다. */
	private static BigInteger word(String value) {
		if (value == null) return null;
		String hex = value.startsWith("0x") ? value.substring(2) : value;
		if (hex.length() != 64) return null;
		try {
			return new BigInteger(hex, 16);
		} catch (RuntimeException exception) {
			return null;
		}
	}

	/** indexed address 는 왼쪽을 0으로 채운 32바이트다. */
	private static String indexedAddress(String value) {
		if (value == null) return "";
		String word = value.startsWith("0x") ? value.substring(2) : value;
		if (word.length() != 64 || !word.startsWith("0".repeat(24))) return "";
		return "0x" + word.substring(24);
	}
}
