package com.ssafy.aicc.artwork.service;

import com.ssafy.aicc.artwork.domain.ArtworkOrigin;

public record PreparedArtworkProvenance(
		long artworkId,
		long creatorId,
		ArtworkOrigin origin,
		String contentHash,
		String metadataHash,
		String metadataUri
) {
}
