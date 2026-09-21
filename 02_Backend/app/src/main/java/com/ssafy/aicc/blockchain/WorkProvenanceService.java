package com.ssafy.aicc.blockchain;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.blockchain.application.WorkRegistrationStatus;
import com.ssafy.aicc.blockchain.application.WorkRegistrationStatusService;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class WorkProvenanceService {

	private final ArtworkRepository artworks;
	private final WorkRegistrationStatusService registrations;

	public WorkProvenanceService(
			ArtworkRepository artworks,
			WorkRegistrationStatusService registrations
	) {
		this.artworks = artworks;
		this.registrations = registrations;
	}

	@Transactional(readOnly = true)
	public WorkProvenanceResponse get(long artworkId) {
		Artwork artwork = artworks.findById(artworkId)
				.filter(found -> found.getStatus() == ArtworkStatus.ACTIVE && !found.isHidden())
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		WorkRegistrationStatus registration = registrations.find(artworkId).orElse(null);
		String contentHash = artwork.getImageKeccak256Hash() == null
				? null : "0x" + artwork.getImageKeccak256Hash();
		return new WorkProvenanceResponse(
				Long.toString(artworkId), artwork.getOrigin().name().toLowerCase(), contentHash,
				registration == null ? null : "0x" + registration.metadataHash(),
				registration == null ? null : registration.metadataUri(),
				registration == null ? null : registration.requestId(),
				registration == null ? "NOT_REQUESTED" : registration.status().name(),
				registration == null ? null : registration.txHash(),
				registration == null ? null : registration.contractAddress(),
				registration == null ? null : registration.blockNumber(),
				registration == null ? 0 : registration.confirmationCount(),
				artwork.getOnchainWorkId() == null ? null : artwork.getOnchainWorkId().toString(),
				artwork.getOnchainConfirmedAt());
	}
}
