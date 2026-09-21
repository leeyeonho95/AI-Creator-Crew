package com.ssafy.aicc.blockchain.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

/**
 * 안목 게임 세트 보상의 불변 입력.
 *
 * <p>{@link SessionRewardPayload} 와 <b>가장 크게 다른 점은 금액이 payload 안에 있다</b>는 것이다.
 * 세션 보상은 완료 쌍 수만 넘기고 단가는 컨트랙트가 정하지만(쌍당 2 T), 게임은 난이도에 따라
 * 세트당 금액이 달라 오프체인에서 계산해 넘긴다.
 *
 * <p>그래서 금액이 <b>멱등성 해시에 들어가야 한다.</b> 빠뜨리면 같은 세트를 다른 금액으로 다시
 * 요청해도 「이미 처리된 요청」으로 조용히 통과하고, 처음 넣은 금액이 지급된다. 금액을 canonical
 * payload 에 넣어 두면 그런 재요청이 {@link BlockchainIdempotencyConflictException} 으로 드러난다.
 */
record GameRewardPayload(
		long claimId,
		String walletAddress,
		int amountTokens,
		String requestId,
		String canonicalPayload,
		String payloadHash
) {

	private static final String PAYLOAD_VERSION = "v1";
	private static final Pattern WALLET_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");

	/**
	 * 한 세트가 줄 수 있는 최대 토큰.
	 *
	 * <p>현재 난이도별 단가는 2·5·9 T 다. 상한을 크게 잡아도 되지만, <b>자릿수를 잘못 넘긴 요청이
	 * 체인까지 가는 것보다 여기서 막히는 편이 낫다.</b> 단가 정책이 바뀌면 이 값을 같이 올린다.
	 */
	static final int MAX_AMOUNT_TOKENS = 1_000;

	static GameRewardPayload create(long claimId, String walletAddress, int amountTokens) {
		if (claimId <= 0) {
			throw new IllegalArgumentException("claimId must be greater than zero");
		}
		if (amountTokens <= 0 || amountTokens > MAX_AMOUNT_TOKENS) {
			throw new IllegalArgumentException(
					"amountTokens must be between 1 and " + MAX_AMOUNT_TOKENS);
		}

		String normalizedAddress = normalizeWalletAddress(walletAddress);
		String requestId = "reward:game:" + claimId;
		String canonicalPayload = String.join(
				"|",
				BlockchainRequestType.GAME_REWARD.name(),
				PAYLOAD_VERSION,
				String.valueOf(claimId),
				normalizedAddress,
				String.valueOf(amountTokens)
		);
		return new GameRewardPayload(
				claimId,
				normalizedAddress,
				amountTokens,
				requestId,
				canonicalPayload,
				sha256(canonicalPayload)
		);
	}

	static GameRewardPayload verify(
			BlockchainRequest request,
			long claimId,
			String walletAddress,
			int amountTokens
	) {
		GameRewardPayload expected = create(claimId, walletAddress, amountTokens);
		if (request.getRequestType() != BlockchainRequestType.GAME_REWARD
				|| request.getReferenceType() != BlockchainReferenceType.REWARD_CLAIM
				|| !String.valueOf(claimId).equals(request.getReferenceId())
				|| !expected.requestId().equals(request.getRequestId())
				|| !expected.canonicalPayload().equals(request.getCanonicalPayload())
				|| !expected.payloadHash().equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}
		return expected;
	}

	static GameRewardPayload verify(BlockchainRequest request) {
		try {
			String[] fields = request.getCanonicalPayload().split("\\|", -1);
			if (fields.length != 5
					|| !BlockchainRequestType.GAME_REWARD.name().equals(fields[0])
					|| !PAYLOAD_VERSION.equals(fields[1])) {
				throw new BlockchainIdempotencyConflictException();
			}
			long claimId = Long.parseLong(fields[2]);
			int amountTokens = Integer.parseInt(fields[4]);
			return verify(request, claimId, fields[3], amountTokens);
		} catch (NumberFormatException exception) {
			throw new BlockchainIdempotencyConflictException();
		}
	}

	private static String normalizeWalletAddress(String walletAddress) {
		if (walletAddress == null || !WALLET_ADDRESS.matcher(walletAddress).matches()) {
			throw new IllegalArgumentException("walletAddress must be a 20-byte hexadecimal address");
		}
		return walletAddress.toLowerCase(Locale.ROOT);
	}

	private static String sha256(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
