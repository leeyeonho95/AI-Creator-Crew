package com.ssafy.aicc.artwork.service;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class ArtworkAnalysisService {
	private final ArtworkRepository artworks;
	private final AiAnalysisJobRepository jobs;
	private final ArtworkTagRepository artworkTags;
	private final boolean analysisEnabled;

	public ArtworkAnalysisService(ArtworkRepository artworks, AiAnalysisJobRepository jobs,
			ArtworkTagRepository artworkTags,
			@Value("${aicc.ai.enabled:false}") boolean analysisEnabled) {
		this.artworks = artworks;
		this.jobs = jobs;
		this.artworkTags = artworkTags;
		this.analysisEnabled = analysisEnabled;
	}

	@Transactional(readOnly = true)
	public WorkAnalysisResponse get(long userId, long artworkId) {
		Artwork artwork = owned(userId, artworkId, false);
		AiAnalysisJob job = latest(artworkId);
		return response(artwork, job);
	}

	@Transactional
	public WorkAnalysisResponse retry(long userId, long artworkId) {
		if (!analysisEnabled) throw new BusinessException(ArtworkErrorCode.AI_ANALYSIS_UNAVAILABLE);
		// Lock the artwork first so concurrent retries cannot both create the next revision.
		Artwork artwork = owned(userId, artworkId, true);
		AiAnalysisJob previous = latest(artworkId);
		if (artwork.getStatus() != ArtworkStatus.ANALYSIS_PENDING
				|| previous.getStatus() != AiAnalysisJobStatus.FAILED) {
			throw new BusinessException(ArtworkErrorCode.ANALYSIS_NOT_RETRYABLE);
		}
		AiAnalysisJob next = jobs.saveAndFlush(AiAnalysisJob.queue(
				artworkId, previous.getRevision() + 1, UUID.randomUUID()));
		return response(artwork, next);
	}

	private Artwork owned(long userId, long artworkId, boolean lock) {
		return (lock ? artworks.findByIdForUpdate(artworkId) : artworks.findById(artworkId))
				.filter(artwork -> artwork.getCreatorId().equals(userId))
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}

	private AiAnalysisJob latest(long artworkId) {
		return jobs.findTopByArtworkIdOrderByRevisionDesc(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}

	private WorkAnalysisResponse response(Artwork artwork, AiAnalysisJob job) {
		List<WorkAnalysisResponse.AppliedTag> tags = artwork.getStatus() == ArtworkStatus.ACTIVE
				? artworkTags.findAllByIdArtworkId(artwork.getId()).stream()
						.map(link -> new WorkAnalysisResponse.AppliedTag(
								link.getTag().getCode(), link.getTag().getDisplayName(),
								link.getTag().getCategory().name(), link.isPrimaryStyle()))
						.sorted(Comparator.comparing(WorkAnalysisResponse.AppliedTag::category)
								.thenComparing(WorkAnalysisResponse.AppliedTag::code))
						.toList()
				: List.of();
		return new WorkAnalysisResponse(
				String.valueOf(artwork.getId()), artwork.getStatus().name(), job.getStatus().name(),
				job.getRevision(), job.getTaggingStatus() == null ? null : job.getTaggingStatus().name(),
				job.getModerationDecision() == null ? null : job.getModerationDecision().name(),
				artwork.getStatus() == ArtworkStatus.ANALYSIS_PENDING && job.getStatus() == AiAnalysisJobStatus.FAILED,
				job.getUpdatedAt(), tags);
	}
}
