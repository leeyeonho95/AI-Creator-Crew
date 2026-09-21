package com.ssafy.aicc.artwork.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;

@Service
public class AiAnalysisJobClaimService {

	private final AiAnalysisJobRepository jobRepository;

	public AiAnalysisJobClaimService(AiAnalysisJobRepository jobRepository) {
		this.jobRepository = jobRepository;
	}

	@Transactional
	public Optional<ClaimedAiAnalysisJob> claimNext(OffsetDateTime now, Duration leaseDuration) {
		if (now == null) {
			throw new IllegalArgumentException("now is required");
		}
		if (leaseDuration == null || leaseDuration.isZero() || leaseDuration.isNegative()) {
			throw new IllegalArgumentException("leaseDuration must be greater than zero");
		}

		OffsetDateTime leaseUntil = now.plus(leaseDuration);
		for (Long jobId : jobRepository.findClaimCandidates(now, PageRequest.of(0, 10))) {
			if (jobRepository.claim(jobId, now, leaseUntil) == 1) {
				AiAnalysisJob claimed = jobRepository.findById(jobId)
						.orElseThrow(() -> new IllegalStateException("claimed AI analysis job does not exist"));
				return Optional.of(toClaim(claimed));
			}
		}
		return Optional.empty();
	}

	private ClaimedAiAnalysisJob toClaim(AiAnalysisJob job) {
		return new ClaimedAiAnalysisJob(
				job.getId(),
				job.getArtworkId(),
				job.getRevision(),
				job.getRequestId(),
				job.getAttemptCount(),
				job.getLeaseUntil()
		);
	}
}
