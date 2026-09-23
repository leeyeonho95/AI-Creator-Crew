package com.ssafy.aicc.blockchain;

import java.math.BigInteger;
import java.time.OffsetDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.blockchain.application.BlockchainSubmissionStateException;
import com.ssafy.aicc.blockchain.application.WorkRegistrationConfirmationProjection;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class ArtworkWorkRegistrationConfirmationProjection
		implements WorkRegistrationConfirmationProjection {

	private final ArtworkRepository artworks;

	public ArtworkWorkRegistrationConfirmationProjection(ArtworkRepository artworks) {
		this.artworks = artworks;
	}

	@Override
	public void confirm(long artworkId, BigInteger workId, OffsetDateTime confirmedAt) {
		Artwork artwork = artworks.findByIdForUpdate(artworkId)
				.orElseThrow(() -> new BlockchainSubmissionStateException("artwork not found"));
		artwork.recordOnchainRegistration(workId, confirmedAt);
	}
}
