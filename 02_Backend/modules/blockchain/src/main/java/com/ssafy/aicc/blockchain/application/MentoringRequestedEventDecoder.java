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
 * {@code MentoringEscrow} 가 남긴 영수증을 읽는다. 예치({@code Requested})와
 * 거절({@code Declined}) 둘 다 <b>사용자가 직접 서명</b>하므로 서버가 확인해야 한다.
 * 릴레이어가 제출하는 지급({@code Released})도 확정 전에 요청 번호와 이벤트를 확인한다.
 *
 * <pre>
 * event Requested(
 *     uint256 indexed id, address indexed mentee, address indexed mentor,
 *     uint8 styleId, uint256 amount, uint64 deadline)
 * </pre>
 *
 * <p><b>금액을 우리 DB 에서 가져오지 않는다.</b> 컨트랙트가 호출 시점의 멘토 설정값으로
 * 잠그고 그 값을 이벤트에 박는다. 우리 {@code users.mentor_price} 는 표시용 캐시라
 * 체인과 어긋나 있을 수 있고, 어긋났을 때 <b>실제로 잠긴 금액은 체인 쪽</b>이다.
 * 그래서 읽어서 쓴다.
 *
 * <p>topics 는 [서명, id, mentee, mentor] 넷이고 data 에 styleId·amount·deadline 이 순서대로
 * 32바이트씩 들어 있다. indexed 가 셋이라 data 는 세 워드다.
 */
@Component
public class MentoringRequestedEventDecoder {

	private static final String EVENT_SIGNATURE =
			"Requested(uint256,address,address,uint8,uint256,uint64)";
	private static final String EVENT_TOPIC = "0x" + HexFormat.of().formatHex(
			new Keccak.Digest256().digest(EVENT_SIGNATURE.getBytes(StandardCharsets.UTF_8)));

	private static final String DECLINED_TOPIC = "0x" + HexFormat.of().formatHex(
			new Keccak.Digest256().digest(
					"Declined(uint256,address,uint256)".getBytes(StandardCharsets.UTF_8)));
	private static final String RELEASED_TOPIC = "0x" + HexFormat.of().formatHex(
			new Keccak.Digest256().digest(
					"Released(uint256,address,uint256)".getBytes(StandardCharsets.UTF_8)));
	private static final String REFUNDED_TOPIC = "0x" + HexFormat.of().formatHex(
			new Keccak.Digest256().digest(
					"Refunded(uint256,address,uint256)".getBytes(StandardCharsets.UTF_8)));

	/** CrewToken 은 18 decimals 다. 사람이 세는 1 T 가 1e18 이다. */
	private static final BigInteger WEI_PER_TOKEN = BigInteger.TEN.pow(18);

	private static final int WORD = 64;

	/**
	 * 이 영수증이 「그 사람이 그 멘토에게 건 예치」인지 보고, 맞으면 내용을 돌려준다.
	 *
	 * <p><b>맞는 것이 하나일 때만 받는다.</b> 한 트랜잭션에 같은 이벤트가 여럿 있으면 어느
	 * 것을 이 요청으로 볼지 정할 수 없다 — 그때는 없는 것으로 본다.
	 *
	 * @param menteeAddress 요청을 건 사람의 지갑. 남이 건 예치로 내 요청을 세울 수 없어야 한다
	 * @param mentorAddress 받을 멘토의 지갑. 엉뚱한 멘토에게 건 것을 가져다 쓸 수 없어야 한다
	 */
	public Optional<Escrowed> decode(
			RpcTransactionReceipt receipt,
			String escrowAddress,
			String menteeAddress,
			String mentorAddress
	) {
		if (!receipt.successful()) {
			return Optional.empty();
		}
		List<RpcLog> matching = receipt.logs().stream()
				.filter(log -> escrowAddress.equalsIgnoreCase(log.address()))
				.filter(log -> log.topics().size() == 4)
				.filter(log -> EVENT_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.filter(log -> menteeAddress.equalsIgnoreCase(indexedAddress(log.topics().get(2))))
				.filter(log -> mentorAddress.equalsIgnoreCase(indexedAddress(log.topics().get(3))))
				.toList();
		if (matching.size() != 1) {
			return Optional.empty();
		}

		RpcLog log = matching.get(0);
		String data = strip(log.data());
		if (data.length() < WORD * 3 || !data.matches("[0-9a-fA-F]+")) {
			return Optional.empty();
		}

		BigInteger requestId = word(log.topics().get(1));
		BigInteger styleId = new BigInteger(data.substring(0, WORD), 16);
		BigInteger amountWei = new BigInteger(data.substring(WORD, WORD * 2), 16);
		BigInteger deadline = new BigInteger(data.substring(WORD * 2, WORD * 3), 16);

		/* 금액은 1 T 단위로 떨어져야 한다. 컨트랙트가 MIN_PRICE = 1e18 로 막고 있어
		   소수가 나올 수 없는데, 나왔다면 우리가 이벤트를 잘못 읽은 것이다 */
		BigInteger[] divided = amountWei.divideAndRemainder(WEI_PER_TOKEN);
		if (divided[1].signum() != 0 || divided[0].signum() <= 0) {
			return Optional.empty();
		}

		return Optional.of(new Escrowed(
				requestId, styleId.intValue(), divided[0].intValue(), deadline.longValue()));
	}

	/**
	 * 이 영수증이 「그 요청을 거절한 것」인지 본다.
	 *
	 * <pre>event Declined(uint256 indexed id, address indexed mentee, uint256 amount)</pre>
	 *
	 * <p><b>거절도 멘토가 직접 서명한다.</b> 컨트랙트가 {@code msg.sender != r.mentor} 를
	 * {@code NotMentor} 로 막는다 — 접근제어가 없으면 아무나 남의 요청을 취소시켜 멘토
	 * 수입을 막을 수 있다. 그래서 릴레이어가 대신 못 부르고, 화면이 서명한 영수증을 가져온다.
	 *
	 * <p>확인 없이 DECLINED 로 적으면 <b>돈은 아직 에스크로에 잠겨 있는데</b> 화면은
	 * 「돌려받았다」고 말하게 된다.
	 */
	public boolean isDeclined(
			RpcTransactionReceipt receipt, String escrowAddress, BigInteger requestId) {
		if (!receipt.successful()) {
			return false;
		}
		return receipt.logs().stream()
				.filter(log -> escrowAddress.equalsIgnoreCase(log.address()))
				.filter(log -> log.topics().size() == 3)
				.filter(log -> DECLINED_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.anyMatch(log -> requestId.equals(word(log.topics().get(1))));
	}

	public boolean isReleased(
			RpcTransactionReceipt receipt, String escrowAddress, BigInteger requestId
	) {
		if (!receipt.successful()) return false;
		return receipt.logs().stream()
				.filter(log -> escrowAddress.equalsIgnoreCase(log.address()))
				.filter(log -> log.topics().size() == 3)
				.filter(log -> RELEASED_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.filter(log -> requestId.equals(word(log.topics().get(1))))
				.anyMatch(log -> strip(log.data()).length() == WORD
						&& word(log.data()).signum() > 0);
	}

	public boolean isRefunded(
			RpcTransactionReceipt receipt, String escrowAddress, BigInteger requestId
	) {
		if (!receipt.successful()) return false;
		return receipt.logs().stream()
				.filter(log -> escrowAddress.equalsIgnoreCase(log.address()))
				.filter(log -> log.topics().size() == 3)
				.filter(log -> REFUNDED_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.filter(log -> requestId.equals(word(log.topics().get(1))))
				.anyMatch(log -> strip(log.data()).length() == WORD
						&& word(log.data()).signum() > 0);
	}

	/**
	 * @param requestId 컨트랙트가 발급한 요청 번호. {@code release()} 를 부를 때 쓴다
	 * @param styleId   uint8. 우리 {@code tags.id} 를 그대로 싣는다
	 * @param price     사람이 세는 단위(T)
	 * @param deadline  epoch 초. 컨트랙트가 정한 반환 시각이다
	 */
	public record Escrowed(BigInteger requestId, int styleId, int price, long deadline) {
	}

	private static String indexedAddress(String topic) {
		String hex = strip(topic);
		return hex.length() < 40 ? "" : "0x" + hex.substring(hex.length() - 40);
	}

	private static BigInteger word(String value) {
		String hex = strip(value);
		return hex.matches("[0-9a-fA-F]+") ? new BigInteger(hex, 16) : BigInteger.valueOf(-1);
	}

	private static String strip(String value) {
		if (value == null) {
			return "";
		}
		String trimmed = value.trim();
		return trimmed.startsWith("0x") || trimmed.startsWith("0X") ? trimmed.substring(2) : trimmed;
	}
}
