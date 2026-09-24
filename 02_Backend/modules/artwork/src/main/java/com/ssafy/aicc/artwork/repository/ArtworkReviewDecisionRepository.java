package com.ssafy.aicc.artwork.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.ArtworkReviewDecision;

public interface ArtworkReviewDecisionRepository extends JpaRepository<ArtworkReviewDecision, Long> {
}
