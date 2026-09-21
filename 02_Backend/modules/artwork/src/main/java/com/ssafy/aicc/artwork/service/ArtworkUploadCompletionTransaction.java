package com.ssafy.aicc.artwork.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.storage.ArtworkImageInspector;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class ArtworkUploadCompletionTransaction {

	private static final int INITIAL_ANALYSIS_REVISION = 1;

	private final ArtworkRepository artworkRepository;
	private final AiAnalysisJobRepository analysisJobRepository;

	public ArtworkUploadCompletionTransaction(
			ArtworkRepository artworkRepository,
			AiAnalysisJobRepository analysisJobRepository
	) {
		this.artworkRepository = artworkRepository;
		this.analysisJobRepository = analysisJobRepository;
	}

	@Transactional
	public Artwork complete(long creatorId, long artworkId, ArtworkImageInspector.InspectedImage image) {
		Artwork artwork = artworkRepository.findByIdForUpdate(artworkId)
				.filter(candidate -> candidate.getCreatorId().equals(creatorId))
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

		if (artwork.getStatus() == ArtworkStatus.ACTIVE) {
			return artwork;
		}
		if (isAnalysisStarted(artwork.getStatus())) {
			ensureAnalysisJobExists(artworkId);
			return artwork;
		}
		if (artwork.getStatus() != ArtworkStatus.UPLOAD_PENDING) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "완료할 수 없는 작품 상태입니다.");
		}

		artworkRepository.findByCreatorIdAndImageSha256Hash(creatorId, image.sha256())
				.filter(existing -> !existing.getId().equals(artworkId))
				.ifPresent(existing -> {
					throw new BusinessException(ArtworkErrorCode.DUPLICATE_CONTENT);
				});

		artwork.completeUpload(
				image.contentType(),
				image.sizeBytes(),
				image.width(),
				image.height(),
				image.sha256(),
				image.keccak256(),
				OffsetDateTime.now(Clock.systemUTC())
		);
		analysisJobRepository.save(AiAnalysisJob.queue(artworkId, INITIAL_ANALYSIS_REVISION, UUID.randomUUID()));
		return artwork;
	}

	private boolean isAnalysisStarted(ArtworkStatus status) {
		return status == ArtworkStatus.ANALYSIS_PENDING
				|| status == ArtworkStatus.REVIEW_NEEDED
				|| status == ArtworkStatus.REJECTED;
	}

	private void ensureAnalysisJobExists(long artworkId) {
		if (analysisJobRepository.findByArtworkIdAndRevision(artworkId, INITIAL_ANALYSIS_REVISION).isEmpty()) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "작품 상태와 AI 분석 작업이 일치하지 않습니다.");
		}
	}
}
