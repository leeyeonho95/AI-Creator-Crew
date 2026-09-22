package com.ssafy.aicc.artwork.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobTag;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobTagRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 관리자 검수 결과를 작품에 반영한다(SC-30).
 *
 * <p><b>승인은 상태만 바꾸는 일이 아니다.</b> {@link AiAnalysisResultService} 는 판정이
 * {@code allow} 로 나 곧장 {@code ACTIVE} 가 될 때만 AI 태그를 {@code artwork_tags} 에 옮긴다.
 * {@code REVIEW_NEEDED} 로 보류된 작품은 태그가 {@code ai_analysis_job_tags} 에만 남아 있고
 * 적용되지 않은 상태다. 그래서 승인하면서 태그를 같이 옮기지 않으면
 *
 * <ul>
 *   <li>작품이 사용자가 선언한 화풍({@code TagSource.USER})을 그대로 달고 공개되고,</li>
 *   <li>{@code WorkRegistrationRequestTransaction} 이 대표 화풍 Tag 의 {@code source} 가
 *       {@code AI} 인 것만 후보로 잡으므로 <b>온체인 등록이 영영 일어나지 않는다.</b></li>
 * </ul>
 *
 * <p>이 클래스가 artwork 모듈에 있는 이유도 같다 — 「AI 태그를 적용하면서 ACTIVE 로 만든다」는
 * 불변식의 주인이 {@link AiAnalysisResultService} 이고, 둘은 나란히 있어야 한다.
 */
@Service
public class ArtworkReviewDecisionService {

	private static final Logger log = LoggerFactory.getLogger(ArtworkReviewDecisionService.class);

	private final ArtworkRepository artworks;
	private final AiAnalysisJobRepository jobs;
	private final AiAnalysisJobTagRepository jobTags;
	private final ArtworkTagRepository appliedTags;
	private final ApplicationEventPublisher events;

	public ArtworkReviewDecisionService(
			ArtworkRepository artworks,
			AiAnalysisJobRepository jobs,
			AiAnalysisJobTagRepository jobTags,
			ArtworkTagRepository appliedTags,
			ApplicationEventPublisher events
	) {
		this.artworks = artworks;
		this.jobs = jobs;
		this.jobTags = jobTags;
		this.appliedTags = appliedTags;
		this.events = events;
	}

	/**
	 * 승인. 보류 중 계산해 둔 AI 태그를 적용하고 공개한다.
	 *
	 * <p>분석이 태깅에 실패한 작품은 옮길 태그가 없다. 그때는 사용자가 선언한 태그를 그대로 두고
	 * 공개만 한다 — 화면이 빈 칸이 되는 것보다 낫고, 온체인 등록은 어차피 AI 태그가 없어 걸러진다.
	 */
	@Transactional
	public void approve(long artworkId) {
		Artwork artwork = pending(artworkId);
		applyAnalysisTags(artwork);
		artwork.applyReviewDecision(ArtworkStatus.ACTIVE);
		events.publishEvent(new ArtworkAnalysisCompletedEvent(artwork.getId()));
		log.info("Artwork approved by admin review. artworkId={}", artworkId);
	}

	/** 반려. 태그는 건드리지 않는다 — 공개되지 않으므로 옮길 이유가 없다. */
	@Transactional
	public void reject(long artworkId) {
		Artwork artwork = pending(artworkId);
		artwork.applyReviewDecision(ArtworkStatus.REJECTED);
		log.info("Artwork rejected by admin review. artworkId={}", artworkId);
	}

	private Artwork pending(long artworkId) {
		Artwork artwork = artworks.findByIdForUpdate(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		if (artwork.getStatus() != ArtworkStatus.REVIEW_NEEDED) {
			throw new BusinessException(ArtworkErrorCode.REVIEW_NOT_PENDING);
		}
		return artwork;
	}

	/**
	 * {@code ai_analysis_job_tags} 에 계산돼 있던 태그를 {@code artwork_tags} 로 옮긴다.
	 *
	 * <p>{@link AiAnalysisResultService} 가 {@code ACTIVE} 로 갈 때 하는 것과 같은 일이다 —
	 * 해시태그는 사용자의 것이므로 남기고, 화풍·주제·분위기만 AI 것으로 갈아 끼운다.
	 */
	private void applyAnalysisTags(Artwork artwork) {
		AiAnalysisJob job = jobs.findTopByArtworkIdOrderByRevisionDesc(artwork.getId()).orElse(null);
		if (job == null) return;
		List<AiAnalysisJobTag> analyzed = jobTags.findAllByAnalysisJobId(job.getId());
		if (analyzed.isEmpty()) return;

		appliedTags.deleteAll(appliedTags.findAllByIdArtworkId(artwork.getId()).stream()
				.filter(link -> link.getTag().getCategory() != TagCategory.HASHTAG)
				.toList());
		appliedTags.flush();

		for (AiAnalysisJobTag analysis : analyzed) {
			appliedTags.save(ArtworkTag.assign(
					artwork,
					analysis.getTag(),
					analysis.getAxis() == TagCategory.STYLE,
					TagSource.AI,
					analysis.getConfidence()));
		}
	}
}
