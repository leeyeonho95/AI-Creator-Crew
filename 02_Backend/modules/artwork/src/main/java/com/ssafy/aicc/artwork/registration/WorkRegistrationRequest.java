package com.ssafy.aicc.artwork.registration;

/** Snapshot sent to Blockchain Service after the Artwork transaction commits. */
public record WorkRegistrationRequest(
		long artworkId,
		int styleId,
		String contentHash,
		String metadataHash,
		String origin,
		String creatorAddress,
		String metadataUri
) {
}
