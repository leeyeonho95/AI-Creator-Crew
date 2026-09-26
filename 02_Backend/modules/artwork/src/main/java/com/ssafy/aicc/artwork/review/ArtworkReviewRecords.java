package com.ssafy.aicc.artwork.review;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.ArtworkReviewDecision;
import com.ssafy.aicc.artwork.repository.ArtworkReviewDecisionRepository;

/**
 * 관리자 검수 결정 조회(결정 #34). 온체인 등록 판정이 "모델은 보류했지만 사람이 승인했는가"를 여기서 묻는다 — 결정 기록은
 * Artwork 소유라 다른 곳이 표를 직접 읽지 않는다.
 */
@Service
public class ArtworkReviewRecords {

	private final ArtworkReviewDecisionRepository decisions;

	ArtworkReviewRecords(ArtworkReviewDecisionRepository decisions) {
		this.decisions = decisions;
	}

	@Transactional(readOnly = true)
	public boolean approvedByAdmin(long artworkId) {
		return decisions.findById(artworkId).filter(ArtworkReviewDecision::isApproved).isPresent();
	}
}
