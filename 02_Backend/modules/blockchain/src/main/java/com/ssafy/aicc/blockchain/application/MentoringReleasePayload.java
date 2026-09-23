package com.ssafy.aicc.blockchain.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

record MentoringReleasePayload(
		long threadId, long escrowRequestId, String requestId, String canonicalPayload, String payloadHash
) {
	// The current Node listener accepts requestId as a JavaScript number.
	private static final long MAX_SAFE_LISTENER_ID = 9_007_199_254_740_991L;

	static MentoringReleasePayload create(MentoringReleaseCommand command) {
		if (command == null || command.threadId() <= 0
				|| command.escrowRequestId() <= 0 || command.escrowRequestId() > MAX_SAFE_LISTENER_ID) {
			throw new IllegalArgumentException("threadId and safe escrowRequestId must be positive");
		}
		String requestId = "mentoring:release:" + command.escrowRequestId();
		String canonical = "MENTORING_RELEASE|v1|" + command.escrowRequestId()
				+ "|" + command.threadId();
		return new MentoringReleasePayload(
				command.threadId(), command.escrowRequestId(), requestId, canonical, sha256(canonical));
	}

	static MentoringReleasePayload verify(BlockchainRequest request, MentoringReleaseCommand command) {
		MentoringReleasePayload expected = create(command);
		if (request.getRequestType() != BlockchainRequestType.MENTORING_RELEASE
				|| request.getReferenceType() != BlockchainReferenceType.MENTORING_ESCROW
				|| !Long.toString(expected.escrowRequestId()).equals(request.getReferenceId())
				|| !expected.requestId().equals(request.getRequestId())
				|| !expected.canonicalPayload().equals(request.getCanonicalPayload())
				|| !expected.payloadHash().equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}
		return expected;
	}

	static MentoringReleasePayload verify(BlockchainRequest request) {
		String[] values = request.getCanonicalPayload().split("\\|", -1);
		if (values.length != 4 || !"MENTORING_RELEASE".equals(values[0])
				|| !"v1".equals(values[1])) {
			throw new BlockchainIdempotencyConflictException();
		}
		try {
			return verify(request, new MentoringReleaseCommand(
					Long.parseLong(values[3]), Long.parseLong(values[2])));
		} catch (IllegalArgumentException exception) {
			throw new BlockchainIdempotencyConflictException();
		}
	}

	private static String sha256(String canonical) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
