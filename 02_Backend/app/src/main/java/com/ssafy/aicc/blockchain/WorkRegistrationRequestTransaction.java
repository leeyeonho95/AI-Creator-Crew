package com.ssafy.aicc.blockchain;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus;
import com.ssafy.aicc.artwork.domain.AiComponentStatus;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.ModerationDecision;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.blockchain.application.WorkRegistrationCommand;
import com.ssafy.aicc.blockchain.application.WorkRegistrationResult;
import com.ssafy.aicc.blockchain.application.WorkRegistrationService;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.repository.UserRepository;

@Component
public class WorkRegistrationRequestTransaction {
	private final ArtworkRepository artworks;
	private final AiAnalysisJobRepository analysisJobs;
	private final ArtworkTagRepository artworkTags;
	private final UserRepository users;
	private final WorkRegistrationService registrations;

	public WorkRegistrationRequestTransaction(
			ArtworkRepository artworks,
			AiAnalysisJobRepository analysisJobs,
			ArtworkTagRepository artworkTags,
			UserRepository users,
			WorkRegistrationService registrations
	) {
		this.artworks = artworks;
		this.analysisJobs = analysisJobs;
		this.artworkTags = artworkTags;
		this.users = users;
		this.registrations = registrations;
	}

	@Transactional(readOnly = true)
	public boolean isEligible(long artworkId) {
		return candidate(artworks.findById(artworkId).orElse(null)).isPresent();
	}

	@Transactional
	public Optional<WorkRegistrationResult> createRequest(PreparedArtworkProvenance provenance) {
		Artwork artwork = artworks.findByIdForUpdate(provenance.artworkId()).orElse(null);
		Optional<RegistrationCandidate> found = candidate(artwork);
		if (found.isEmpty()) return Optional.empty();
		RegistrationCandidate candidate = found.get();
		if (artwork == null
				|| artwork.getCreatorId() != provenance.creatorId()
				|| artwork.getOrigin() != provenance.origin()
				|| !provenance.contentHash().equals(artwork.getImageKeccak256Hash())) {
			throw new IllegalStateException("artwork changed while preparing work registration");
		}
		return Optional.of(registrations.request(new WorkRegistrationCommand(
				artwork.getId(), candidate.styleId(), provenance.contentHash(),
				provenance.metadataHash(), provenance.origin().name(), candidate.walletAddress(),
				provenance.metadataUri())));
	}

	private Optional<RegistrationCandidate> candidate(Artwork artwork) {
		if (artwork == null || artwork.getStatus() != ArtworkStatus.ACTIVE || artwork.isHidden()
				|| artwork.getOnchainWorkId() != null) {
			return Optional.empty();
		}
		AiAnalysisJob job = analysisJobs.findTopByArtworkIdOrderByRevisionDesc(artwork.getId()).orElse(null);
		if (job == null || job.getStatus() != AiAnalysisJobStatus.SUCCEEDED
				|| job.getTaggingStatus() != AiComponentStatus.ok
				|| job.getModerationStatus() != AiComponentStatus.ok
				|| job.getModerationDecision() != ModerationDecision.allow
				|| !Boolean.FALSE.equals(job.getMockResult())) {
			return Optional.empty();
		}
		List<ArtworkTag> primaryStyles = artworkTags.findAllByIdArtworkId(artwork.getId()).stream()
				.filter(ArtworkTag::isPrimaryStyle)
				.filter(link -> link.getSource() == TagSource.AI)
				.filter(link -> link.getTag().getCategory() == TagCategory.STYLE)
				.toList();
		if (primaryStyles.size() != 1) return Optional.empty();
		long styleId = primaryStyles.get(0).getTag().getId();
		if (styleId > 255) {
			throw new IllegalStateException("AI primary style id exceeds WorkRegistry uint8 range");
		}
		User creator = users.findById(artwork.getCreatorId()).orElse(null);
		if (creator == null || creator.getWalletAddress() == null || creator.getWalletAddress().isBlank()) {
			return Optional.empty();
		}
		return Optional.of(new RegistrationCandidate((int) styleId, creator.getWalletAddress()));
	}

	private record RegistrationCandidate(int styleId, String walletAddress) {
	}
}
