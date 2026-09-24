package com.ssafy.aicc.artwork.provenance;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.service.ArtworkRegistrationFacts;
import com.ssafy.aicc.artwork.service.ArtworkRegistrationFacts.Facts;
import com.ssafy.aicc.artwork.provenance.WorkRegistrationStatusReader.RegistrationView;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** 작품 출처 화면. 작품 쪽 사실은 Artwork 가 준 요약({@link ArtworkRegistrationFacts})만 읽는다(MSA 3c) */
@Service
public class WorkProvenanceService {

	private final ArtworkRegistrationFacts artworks;
	private final WorkRegistrationStatusReader registrations;

	public WorkProvenanceService(
			ArtworkRegistrationFacts artworks,
			WorkRegistrationStatusReader registrations
	) {
		this.artworks = artworks;
		this.registrations = registrations;
	}

	public WorkProvenanceResponse get(long artworkId) {
		Facts artwork = artworks.find(artworkId)
				.filter(Facts::publiclyVisible)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		RegistrationView registration = registrations.find(artworkId).orElse(null);
		String contentHash = artwork.imageKeccak256Hash() == null
				? null : "0x" + artwork.imageKeccak256Hash();
		return new WorkProvenanceResponse(
				Long.toString(artworkId), artwork.origin().name().toLowerCase(), contentHash,
				registration == null ? null : "0x" + registration.metadataHash(),
				registration == null ? null : registration.metadataUri(),
				registration == null ? null : registration.requestId(),
				registration == null ? "NOT_REQUESTED" : registration.status(),
				registration == null ? null : registration.txHash(),
				registration == null ? null : registration.contractAddress(),
				registration == null ? null : registration.blockNumber(),
				registration == null ? 0 : registration.confirmationCount(),
				artwork.onchainWorkId() == null ? null : artwork.onchainWorkId().toString(),
				artwork.onchainConfirmedAt());
	}

}
