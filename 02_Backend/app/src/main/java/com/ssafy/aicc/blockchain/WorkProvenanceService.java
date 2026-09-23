package com.ssafy.aicc.blockchain;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.blockchain.WorkRegistrationStatusReader.RegistrationView;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class WorkProvenanceService {

	private final ArtworkRepository artworks;
	private final WorkRegistrationStatusReader registrations;

	public WorkProvenanceService(
			ArtworkRepository artworks,
			WorkRegistrationStatusReader registrations
	) {
		this.artworks = artworks;
		this.registrations = registrations;
	}

	public WorkProvenanceResponse get(long artworkId) {
		Artwork artwork = artworks.findById(artworkId)
				.filter(found -> found.getStatus() == ArtworkStatus.ACTIVE && !found.isHidden())
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		RegistrationView registration = registrations.find(artworkId).orElse(null);
		String contentHash = artwork.getImageKeccak256Hash() == null
				? null : "0x" + artwork.getImageKeccak256Hash();
		return new WorkProvenanceResponse(
				Long.toString(artworkId), artwork.getOrigin().name().toLowerCase(), contentHash,
				registration == null ? null : "0x" + registration.metadataHash(),
				registration == null ? null : registration.metadataUri(),
				registration == null ? null : registration.requestId(),
				registration == null ? "NOT_REQUESTED" : registration.status(),
				registration == null ? null : registration.txHash(),
				registration == null ? null : registration.contractAddress(),
				registration == null ? null : registration.blockNumber(),
				registration == null ? 0 : registration.confirmationCount(),
				artwork.getOnchainWorkId() == null ? null : artwork.getOnchainWorkId().toString(),
				artwork.getOnchainConfirmedAt());
	}

}
