package com.ssafy.aicc.artwork.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.AiAnalysisJobTag;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobTagId;

public interface AiAnalysisJobTagRepository extends JpaRepository<AiAnalysisJobTag, AiAnalysisJobTagId> {
}
