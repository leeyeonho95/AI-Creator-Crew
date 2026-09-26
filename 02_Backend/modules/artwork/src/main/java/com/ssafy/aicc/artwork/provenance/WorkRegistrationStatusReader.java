package com.ssafy.aicc.artwork.provenance;

import java.util.Optional;

interface WorkRegistrationStatusReader {
	Optional<RegistrationView> find(long artworkId);

	record RegistrationView(
			String requestId, String status, String metadataHash, String metadataUri,
			String txHash, String contractAddress, Long blockNumber, int confirmationCount
	) {
	}
}
