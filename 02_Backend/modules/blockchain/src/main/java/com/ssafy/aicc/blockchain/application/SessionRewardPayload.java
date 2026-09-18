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

record SessionRewardPayload(
		long claimId,
		String walletAddress,
		int completedPairs,
		String requestId,
		String canonicalPayload,
		String payloadHash
) {

	private static final String PAYLOAD_VERSION = "v1";
	private static final Pattern WALLET_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");

	static SessionRewardPayload create(long claimId, String walletAddress, int completedPairs) {
		if (claimId <= 0) {
			throw new IllegalArgumentException("claimId must be greater than zero");
		}
		if (completedPairs <= 0 || completedPairs > 65_535) {
			throw new IllegalArgumentException("completedPairs must be between 1 and 65535");
		}

		String normalizedAddress = normalizeWalletAddress(walletAddress);
		String requestId = "reward:session:" + claimId;
		String canonicalPayload = String.join(
				"|",
				BlockchainRequestType.SESSION_REWARD.name(),
				PAYLOAD_VERSION,
				String.valueOf(claimId),
				normalizedAddress,
				String.valueOf(completedPairs)
		);
		return new SessionRewardPayload(
				claimId,
				normalizedAddress,
				completedPairs,
				requestId,
				canonicalPayload,
				sha256(canonicalPayload)
		);
	}

	static SessionRewardPayload verify(
			BlockchainRequest request,
			long claimId,
			String walletAddress,
			int completedPairs
	) {
		SessionRewardPayload expected = create(claimId, walletAddress, completedPairs);
		if (request.getRequestType() != BlockchainRequestType.SESSION_REWARD
				|| request.getReferenceType() != BlockchainReferenceType.REWARD_CLAIM
				|| !String.valueOf(claimId).equals(request.getReferenceId())
				|| !expected.requestId().equals(request.getRequestId())
				|| !expected.canonicalPayload().equals(request.getCanonicalPayload())
				|| !expected.payloadHash().equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}
		return expected;
	}

	static SessionRewardPayload verify(BlockchainRequest request) {
		try {
			String[] fields = request.getCanonicalPayload().split("\\|", -1);
			if (fields.length != 5
					|| !BlockchainRequestType.SESSION_REWARD.name().equals(fields[0])
					|| !PAYLOAD_VERSION.equals(fields[1])) {
				throw new BlockchainIdempotencyConflictException();
			}
			long claimId = Long.parseLong(fields[2]);
			int completedPairs = Integer.parseInt(fields[4]);
			return verify(request, claimId, fields[3], completedPairs);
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
