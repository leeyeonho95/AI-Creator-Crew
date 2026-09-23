package com.ssafy.aicc.blockchain;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.blockchain.application.WorkRegistrationStatus;
import com.ssafy.aicc.blockchain.application.WorkRegistrationStatusService;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.WorkRegistrationSnapshot;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class WorkProvenanceService {

	private final ArtworkRepository artworks;
	private final WorkRegistrationStatusService registrations;
	private final ObjectProvider<BlockchainRemoteClient> remoteClient;

	public WorkProvenanceService(
			ArtworkRepository artworks,
			WorkRegistrationStatusService registrations,
			ObjectProvider<BlockchainRemoteClient> remoteClient
	) {
		this.artworks = artworks;
		this.registrations = registrations;
		this.remoteClient = remoteClient;
	}

	public WorkProvenanceResponse get(long artworkId) {
		Artwork artwork = artworks.findById(artworkId)
				.filter(found -> found.getStatus() == ArtworkStatus.ACTIVE && !found.isHidden())
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		BlockchainRemoteClient remote = remoteClient.getIfAvailable();
		RegistrationView registration = remote == null
				? registrations.find(artworkId).map(RegistrationView::from).orElse(null)
				: remote.workRegistration(artworkId).map(RegistrationView::from).orElse(null);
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

	private record RegistrationView(
			String requestId, String status, String metadataHash, String metadataUri,
			String txHash, String contractAddress, Long blockNumber, int confirmationCount
	) {
		static RegistrationView from(WorkRegistrationStatus status) {
			return new RegistrationView(
					status.requestId(), status.status().name(), status.metadataHash(),
					status.metadataUri(), status.txHash(), status.contractAddress(),
					status.blockNumber(), status.confirmationCount());
		}

		static RegistrationView from(WorkRegistrationSnapshot status) {
			return new RegistrationView(
					status.requestId(), status.status(), status.metadataHash(),
					status.metadataUri(), status.txHash(), status.contractAddress(),
					status.blockNumber(), status.confirmationCount());
		}
	}
}
