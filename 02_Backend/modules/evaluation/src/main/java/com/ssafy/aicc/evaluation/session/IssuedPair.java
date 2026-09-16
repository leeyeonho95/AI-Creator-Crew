package com.ssafy.aicc.evaluation.session;

import java.time.Instant;

import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;

/**
 * Redis에 발급된 Pair. {@code pairId}가 곧 1회용 token이다.
 */
public record IssuedPair(
		String pairId,
		long leftArtworkId,
		long rightArtworkId,
		boolean goldStandard,
		GapBand band,
		int position,
		Instant issuedAt
) {

	public IssuedPair {
		if (pairId == null || pairId.isBlank()) {
			throw new IllegalArgumentException("pairId must not be blank");
		}
		if (leftArtworkId == rightArtworkId) {
			throw new IllegalArgumentException("a pair must contain two different artworks");
		}
		if (band == null || issuedAt == null) {
			throw new IllegalArgumentException("band and issuedAt must not be null");
		}
	}

	public static IssuedPair of(String pairId, DrawnPair drawn, Instant issuedAt) {
		return new IssuedPair(pairId, drawn.leftArtworkId(), drawn.rightArtworkId(),
				drawn.goldStandard(), drawn.band(), drawn.position(), issuedAt);
	}

	public boolean contains(long artworkId) {
		return leftArtworkId == artworkId || rightArtworkId == artworkId;
	}
}
