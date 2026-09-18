package com.ssafy.aicc.artwork.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;

public interface AiAnalysisJobRepository extends JpaRepository<AiAnalysisJob, Long> {

	Optional<AiAnalysisJob> findByArtworkIdAndRevision(Long artworkId, int revision);

	Optional<AiAnalysisJob> findByRequestId(UUID requestId);
}
