package com.ssafy.aicc.artwork.provenance;

import java.time.OffsetDateTime;

public record WorkProvenanceResponse(
		String workId,
		String origin,
		String contentHash,
		String metadataHash,
		String metadataUri,
		String requestId,
		String status,
		String txHash,
		String contractAddress,
		Long blockNumber,
		int confirmationCount,
		String onchainWorkId,
		OffsetDateTime onchainConfirmedAt
) {
}
