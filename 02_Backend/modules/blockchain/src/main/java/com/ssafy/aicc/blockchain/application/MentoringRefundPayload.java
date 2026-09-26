package com.ssafy.aicc.blockchain.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

record MentoringRefundPayload(
		long threadId, long escrowRequestId, String requestId, String canonicalPayload, String payloadHash
) {
	private static final long MAX_SAFE_LISTENER_ID = 9_007_199_254_740_991L;

	static MentoringRefundPayload create(MentoringRefundCommand command) {
		if (command == null || command.threadId() <= 0 || command.escrowRequestId() <= 0
				|| command.escrowRequestId() > MAX_SAFE_LISTENER_ID) {
			throw new IllegalArgumentException("threadId and safe escrowRequestId must be positive");
		}
		String requestId = "mentoring:refund:" + command.escrowRequestId();
		String canonical = "MENTORING_REFUND|v1|" + command.escrowRequestId() + "|" + command.threadId();
		try {
			String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(canonical.getBytes(StandardCharsets.UTF_8)));
			return new MentoringRefundPayload(
					command.threadId(), command.escrowRequestId(), requestId, canonical, hash);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}

	static MentoringRefundPayload verify(BlockchainRequest request, MentoringRefundCommand command) {
		MentoringRefundPayload expected = create(command);
		if (request.getRequestType() != BlockchainRequestType.MENTORING_REFUND
				|| request.getReferenceType() != BlockchainReferenceType.MENTORING_ESCROW
				|| !Long.toString(expected.escrowRequestId()).equals(request.getReferenceId())
				|| !expected.requestId().equals(request.getRequestId())
				|| !expected.canonicalPayload().equals(request.getCanonicalPayload())
				|| !expected.payloadHash().equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}
		return expected;
	}

	static MentoringRefundPayload verify(BlockchainRequest request) {
		String[] values = request.getCanonicalPayload().split("\\|", -1);
		if (values.length != 4 || !"MENTORING_REFUND".equals(values[0]) || !"v1".equals(values[1])) {
			throw new BlockchainIdempotencyConflictException();
		}
		try {
			return verify(request, new MentoringRefundCommand(
					Long.parseLong(values[3]), Long.parseLong(values[2])));
		} catch (IllegalArgumentException exception) {
			throw new BlockchainIdempotencyConflictException();
		}
	}
}
