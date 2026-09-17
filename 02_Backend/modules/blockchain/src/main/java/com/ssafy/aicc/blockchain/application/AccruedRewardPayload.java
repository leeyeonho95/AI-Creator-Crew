package com.ssafy.aicc.blockchain.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

record AccruedRewardPayload(
		String walletAddress,
		String amount,
		String requestId,
		String canonicalPayload,
		String payloadHash
) {

	private static final String SIGNUP_REWARD_AMOUNT = "40";
	private static final String PAYLOAD_VERSION = "v1";
	private static final Pattern WALLET_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");

	static AccruedRewardPayload create(String walletAddress) {
		String normalizedAddress = normalizeWalletAddress(walletAddress);
		String requestId = "reward:accrued:" + normalizedAddress;
		String canonicalPayload = String.join(
				"|",
				BlockchainRequestType.ACCRUED_REWARD.name(),
				PAYLOAD_VERSION,
				normalizedAddress,
				SIGNUP_REWARD_AMOUNT
		);
		return new AccruedRewardPayload(
				normalizedAddress,
				SIGNUP_REWARD_AMOUNT,
				requestId,
				canonicalPayload,
				sha256(canonicalPayload)
		);
	}

	static AccruedRewardPayload verify(BlockchainRequest request) {
		AccruedRewardPayload expected = create(request.getReferenceId());
		if (!expected.requestId().equals(request.getRequestId())
				|| !expected.canonicalPayload().equals(request.getCanonicalPayload())
				|| !expected.payloadHash().equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}
		return expected;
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
