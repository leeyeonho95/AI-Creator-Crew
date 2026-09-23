package com.ssafy.aicc.artwork.service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobTag;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobTagRepository;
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
	private final AiAnalysisJobTagRepository jobTags;
	private final boolean analysisEnabled;

	/** 대표 화풍 변경 가능 횟수. 무제한이면 레이팅 세탁에 쓰인다(명세 §8.5). */
	private static final int STYLE_CHANGE_LIMIT = 1;

	public ArtworkAnalysisService(ArtworkRepository artworks, AiAnalysisJobRepository jobs,
			ArtworkTagRepository artworkTags, AiAnalysisJobTagRepository jobTags,
			@Value("${aicc.ai.enabled:false}") boolean analysisEnabled) {
		this.artworks = artworks;
		this.jobs = jobs;
		this.artworkTags = artworkTags;
		this.jobTags = jobTags;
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
		var links = artwork.getStatus() == ArtworkStatus.ACTIVE
				? artworkTags.findAllByIdArtworkId(artwork.getId())
				: List.<com.ssafy.aicc.artwork.domain.ArtworkTag>of();
		List<WorkAnalysisResponse.AppliedTag> tags = links.stream()
				.map(link -> new WorkAnalysisResponse.AppliedTag(
						link.getTag().getCode(), link.getTag().getDisplayName(),
						link.getTag().getCategory().name(), link.isPrimaryStyle()))
				.sorted(Comparator.comparing(WorkAnalysisResponse.AppliedTag::category)
						.thenComparing(WorkAnalysisResponse.AppliedTag::code))
				.toList();
		// 코드 -> 숫자 id. classification 이 화면에 줄 styleId 를 만드는 데 쓴다.
		Map<String, Long> idByCode = links.stream().collect(Collectors.toMap(
				link -> link.getTag().getCode(), link -> link.getTag().getId(),
				(first, second) -> first));
		return new WorkAnalysisResponse(
				String.valueOf(artwork.getId()), artwork.getStatus().name(), job.getStatus().name(),
				job.getRevision(), job.getTaggingStatus() == null ? null : job.getTaggingStatus().name(),
				job.getModerationDecision() == null ? null : job.getModerationDecision().name(),
				artwork.getStatus() == ArtworkStatus.ANALYSIS_PENDING && job.getStatus() == AiAnalysisJobStatus.FAILED,
				job.getUpdatedAt(), tags, classification(job, tags, idByCode));
	}

	/**
	 * 등록 화면이 읽는 블록을 만든다.
	 *
	 * <p>대표 화풍의 확신도는 <b>적용된 태그가 아니라 분석 잡의 결과</b>에서 온다.
	 * {@code artwork_tags} 에는 확신도를 안 적기 때문이다 — 사용자가 직접 고친 태그와
	 * AI 가 붙인 태그가 같은 표에 섞이는데, 사람이 고른 것에 확신도를 붙일 수 없다.
	 *
	 * <p>분석이 아직 안 끝났으면 {@code tags} 가 비어 있고 여기서도 {@code primary} 가
	 * null 이 된다. 화면은 그것을 「AI 가 판단하지 못함」으로 읽고 사용자에게 직접 고르게 한다 —
	 * <b>폴링 중인 상태와 모양이 같아도 된다.</b> 끝났는지는 {@code jobStatus} 로 본다.
	 */
	private WorkAnalysisResponse.Classification classification(
			AiAnalysisJob job, List<WorkAnalysisResponse.AppliedTag> tags, Map<String, Long> idByCode) {
		Map<String, BigDecimal> confidences = jobTags.findAllByAnalysisJobId(job.getId()).stream()
				.collect(Collectors.toMap(
						tag -> tag.getTag().getCode(), AiAnalysisJobTag::getConfidence,
						(first, second) -> first));

		WorkAnalysisResponse.Classification.StyleGuess primary = tags.stream()
				.filter(WorkAnalysisResponse.AppliedTag::primaryStyle)
				.findFirst()
				.map(tag -> new WorkAnalysisResponse.Classification.StyleGuess(
						// **숫자 id 다.** 화면은 이 값을 /api/styles 의 id 와 맞춰 이름을 찾고,
						// 등록할 때 Number() 로 바꿔 primaryStyleId 로 보낸다. 코드(style-1)를
						// 주면 거기서 NaN 이 되어 "스타일 id 가 숫자가 아니다" 로 죽는다.
						styleId(idByCode, tag.code()),
						// 사용자가 직접 고른 대표 화풍은 잡에 없다. 그때는 1.0 - 우리가 아는 한 확실하다.
						confidences.getOrDefault(tag.code(), BigDecimal.ONE).doubleValue()))
				.orElse(null);

		List<String> secondary = tags.stream()
				.filter(tag -> !tag.primaryStyle())
				.map(tag -> styleId(idByCode, tag.code()))
				.toList();
		List<String> names = tags.stream()
				.map(WorkAnalysisResponse.AppliedTag::name)
				.toList();

		return new WorkAnalysisResponse.Classification(
				primary,
				// 대표 외 후보 화풍을 저장하지 않는다. 화면은 빈 배열을 「서버가 확신함」으로 읽는다.
				List.of(),
				secondary,
				names,
				safety(job),
				// 변경 횟수를 세는 컬럼이 없다. 1 로 두면 화면이 「한 번 바꿀 수 있다」로 그린다.
				STYLE_CHANGE_LIMIT);
	}

	/** 태그 코드를 화면이 쓰는 숫자 id 로. 표에 없으면 코드를 그대로 둔다 — 지우면 칸이 빈다. */
	private static String styleId(Map<String, Long> idByCode, String code) {
		Long id = idByCode.get(code);
		return id == null ? code : String.valueOf(id);
	}

	/**
	 * 유해 판정.
	 *
	 * <p><b>지금은 사실상 늘 {@code review} 다.</b> `engine=clip` 에는 판정기가 없어
	 * ML 이 {@code moderation.status=failed} · {@code decision=review} 를 돌려준다.
	 * 이 값을 <b>공개 여부의 게이트로 쓰면 모든 작품이 보류된다</b> — 화면에 보여주기만 한다.
	 */
	private static WorkAnalysisResponse.Classification.Safety safety(AiAnalysisJob job) {
		if (job.getModerationDecision() == null) {
			return new WorkAnalysisResponse.Classification.Safety("review", "분석 전입니다.");
		}
		// ModerationDecision 은 allow|review|block 이고, 화면 스키마는 pass|review|block 이다.
		// 같은 뜻인데 이름이 하나 다르다 — 여기서 옮긴다.
		String verdict = switch (job.getModerationDecision()) {
			case allow -> "pass";
			case block -> "block";
			case review -> "review";
		};
		return new WorkAnalysisResponse.Classification.Safety(
				verdict, "review".equals(verdict) ? "사람 확인이 필요합니다." : null);
	}
}
