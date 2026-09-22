package com.ssafy.aicc.artwork.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.ArtworkOrigin;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class ArtworkProvenanceTransaction {

	private final ArtworkRepository artworks;
	private final ArtworkGenerationMetadataRepository metadata;

	public ArtworkProvenanceTransaction(
			ArtworkRepository artworks,
			ArtworkGenerationMetadataRepository metadata
	) {
		this.artworks = artworks;
		this.metadata = metadata;
	}

	@Transactional(readOnly = true)
	public ProvenanceSource load(long artworkId) {
		Artwork artwork = artworks.findById(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		ArtworkGenerationMetadata generation = metadata.findById(artworkId).orElse(null);
		return new ProvenanceSource(
				artwork.getId(),
				artwork.getCreatorId(),
				artwork.getOrigin(),
				artwork.getImageObjectKey(),
				artwork.getImageKeccak256Hash(),
				generation == null ? null : generation.getPrompt(),
				generation == null ? null : generation.getModelName(),
				generation == null ? null : generation.getSeed());
	}

	@Transactional
	public void recordImageHash(long artworkId, String expectedObjectKey, String hash) {
		Artwork artwork = artworks.findByIdForUpdate(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		if (!artwork.getImageObjectKey().equals(expectedObjectKey)) {
			throw new IllegalStateException("artwork image object changed while preparing provenance");
		}
		artwork.recordImageKeccak256Hash(hash);
	}

	public record ProvenanceSource(
			long artworkId,
			long creatorId,
			ArtworkOrigin origin,
			String imageObjectKey,
			String imageKeccak256Hash,
			String prompt,
			String modelName,
			String seed
	) {
	}
}
