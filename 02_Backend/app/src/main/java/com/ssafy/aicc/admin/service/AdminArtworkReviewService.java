package com.ssafy.aicc.admin.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.domain.ArtworkReviewDecision;
import com.ssafy.aicc.admin.domain.RejectReason;
import com.ssafy.aicc.admin.dto.ReviewDecisionRequest;
import com.ssafy.aicc.admin.dto.ReviewItemResponse;
import com.ssafy.aicc.admin.dto.ReviewQueueResponse;
import com.ssafy.aicc.admin.repository.ArtworkReviewDecisionRepository;
import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.artwork.service.ArtworkReviewDecisionService;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 관리자 작품 검수(SC-30).
 *
 * <p>이 화면이 <b>업로드 흐름의 마지막 관문</b>이다. 배포 기본값인 {@code engine=clip} 에는
 * 유해 판정기가 없어 ML 이 {@code decision=review} 를 돌려주고, 그래서 올라온 작품이 전부
 * {@code REVIEW_NEEDED} 로 쌓인다. 여기서 승인하지 않으면 갤러리에 아무것도 올라가지 않는다.
 */
@Service
public class AdminArtworkReviewService {

	/** 한 화면에 거는 최대 건수. 검수는 사람이 눈으로 보는 일이라 더 내려도 읽지 못한다. */
	private static final int PAGE_SIZE = 50;

	private final ReviewQueueQuery queueQuery;
	private final ArtworkReviewDecisionRepository decisions;
	private final ArtworkReviewDecisionService artworkReview;
	private final ArtworkImageUrlResolver imageUrls;

	public AdminArtworkReviewService(
			ReviewQueueQuery queueQuery,
			ArtworkReviewDecisionRepository decisions,
			ArtworkReviewDecisionService artworkReview,
			ArtworkImageUrlResolver imageUrls
	) {
		this.queueQuery = queueQuery;
		this.decisions = decisions;
		this.artworkReview = artworkReview;
		this.imageUrls = imageUrls;
	}

	@Transactional(readOnly = true)
	public ReviewQueueResponse queue(String tab) {
		List<ReviewItemResponse> items = queueQuery.find(parse(tab), PAGE_SIZE).stream()
				.map(row -> ReviewItemResponse.from(row, imageUrls.resolve(row.imageObjectKey())))
				.toList();
		ReviewQueueQuery.Counts counts = queueQuery.counts();
		return new ReviewQueueResponse(
				items, new ReviewQueueResponse.Counts(counts.pending(), counts.appeal(), counts.done()));
	}

	/**
	 * 승인·반려.
	 *
	 * <p>작품 상태 전이와 결정 기록이 <b>한 트랜잭션</b>이어야 한다. 갈라지면 「공개는 됐는데 왜
	 * 공개됐는지 모르는 작품」이나 그 반대가 생긴다.
	 *
	 * <p>응답으로 방금 처리한 건을 돌려준다 — 화면이 그걸로 목록의 한 줄을 갈아 끼운다.
	 */
	@Transactional
	public ReviewItemResponse decide(long adminId, long artworkId, ReviewDecisionRequest request) {
		String note = request.note() == null ? "" : request.note();
		if (request.approved()) {
			artworkReview.approve(artworkId);
			decisions.saveAndFlush(ArtworkReviewDecision.approve(artworkId, adminId, note));
		} else {
			RejectReason reason = request.reason();
			if (reason == null) {
				throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "반려 사유를 선택해야 합니다.");
			}
			artworkReview.reject(artworkId);
			decisions.saveAndFlush(ArtworkReviewDecision.reject(artworkId, adminId, reason, note));
		}
		// saveAndFlush 여야 한다. 아래는 JPA 가 아니라 raw SQL 이고, Hibernate 는 JPQL 앞에서만
		// 자동 flush 한다 - 그냥 save 하면 방금 넣은 결정을 이 조회가 못 본다.
		return queueQuery.findOne(artworkId)
				.map(row -> ReviewItemResponse.from(row, imageUrls.resolve(row.imageObjectKey())))
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
	}

	private static ReviewQueueQuery.Tab parse(String tab) {
		if (tab == null || tab.isBlank()) return ReviewQueueQuery.Tab.PENDING;
		try {
			return ReviewQueueQuery.Tab.valueOf(tab.trim().toUpperCase());
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "알 수 없는 탭입니다.");
		}
	}
}
