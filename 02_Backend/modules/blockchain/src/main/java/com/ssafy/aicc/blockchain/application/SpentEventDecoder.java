package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;

import org.bouncycastle.jcajce.provider.digest.Keccak;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;

/**
 * {@code CrewToken.spend()} 가 남긴 소각 영수증을 읽는다.
 *
 * <pre>
 * event Spent(address indexed from, uint256 amount, bytes32 indexed reason)
 * </pre>
 *
 * <p><b>왜 서버가 직접 확인하는가.</b> 소각은 사용자의 지갑이 보낸 트랜잭션이라 우리
 * 릴레이어의 {@code blockchain_requests} 에 행이 없다. 화면이 「태웠다」고 알려주는 해시를
 * 그대로 믿고 장부를 닫으면, <b>아무 해시나 보내서 홀드를 풀 수 있다.</b> 영수증을 읽어
 * 「누가·얼마를·무슨 사유로」 셋을 다 맞춰본다.
 *
 * <p>{@code amount} 는 indexed 가 아니라 data 에 있다. topics 는 [서명, from, reason] 셋이다.
 */
@Component
public class SpentEventDecoder {

	private static final String EVENT_SIGNATURE = "Spent(address,uint256,bytes32)";
	private static final String EVENT_TOPIC = topicOf(EVENT_SIGNATURE);

	/**
	 * {@code CrewToken} 이 받는 유일한 생성 사유.
	 *
	 * <p>프론트의 {@code SPEND_REASON}(`shared/lib/wallet.ts`)과 <b>같은 값이어야 한다</b> —
	 * 다르면 컨트랙트가 {@code InvalidSpendReason} 으로 거부하거나, 통과해도 여기서 안 맞는다.
	 */
	private static final String STUDIO_GENERATE_REASON = topicOf("AI_STUDIO_GENERATE");

	/** CrewToken 은 18 decimals 다(`CrewToken.sol`). 사람이 세는 1 T 가 1e18 이다. */
	private static final BigInteger WEI_PER_TOKEN = BigInteger.TEN.pow(18);

	/**
	 * 이 영수증이 「그 사람이 그 금액을 생성 사유로 태운 것」인지 본다.
	 *
	 * @param walletAddress 잡 주인의 지갑. 남이 태운 것으로 내 홀드를 풀 수 없어야 한다
	 * @param tokenAmount   사람이 세는 단위(홀드 금액). 안에서 1e18 을 곱해 맞춘다
	 * @return 맞으면 true. <b>틀린 이유는 구분하지 않는다</b> — 부르는 쪽이 사용자에게 할 말은
	 *         어느 경우든 「영수증을 확인하지 못했습니다」 하나다
	 */
	public boolean isStudioGenerateBurn(
			RpcTransactionReceipt receipt,
			String crewTokenAddress,
			String walletAddress,
			int tokenAmount
	) {
		if (!receipt.successful()) {
			return false;
		}
		BigInteger expected = BigInteger.valueOf(tokenAmount).multiply(WEI_PER_TOKEN);

		return receipt.logs().stream()
				.filter(log -> crewTokenAddress.equalsIgnoreCase(log.address()))
				.filter(log -> log.topics().size() == 3)
				.filter(log -> EVENT_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.filter(log -> STUDIO_GENERATE_REASON.equalsIgnoreCase(log.topics().get(2)))
				.filter(log -> walletAddress.equalsIgnoreCase(indexedAddress(log.topics().get(1))))
				.anyMatch(log -> expected.equals(word(log.data())));
	}

	/** indexed address 는 32바이트로 왼쪽이 0 으로 채워져 온다. 뒤 20바이트가 주소다. */
	private static String indexedAddress(String topic) {
		String hex = strip(topic);
		return hex.length() < 40 ? "" : "0x" + hex.substring(hex.length() - 40);
	}

	/** 잘린 data 나 이상한 값이 와도 던지지 않는다. 안 맞는 것으로 본다. */
	private static BigInteger word(String value) {
		String hex = strip(value);
		if (hex.isEmpty() || !hex.matches("[0-9a-fA-F]+")) {
			return BigInteger.valueOf(-1);
		}
		return new BigInteger(hex, 16);
	}

	private static String strip(String value) {
		if (value == null) {
			return "";
		}
		String trimmed = value.trim();
		return trimmed.startsWith("0x") || trimmed.startsWith("0X") ? trimmed.substring(2) : trimmed;
	}

	private static String topicOf(String text) {
		return "0x" + HexFormat.of().formatHex(
				new Keccak.Digest256().digest(text.getBytes(StandardCharsets.UTF_8)));
	}
}
