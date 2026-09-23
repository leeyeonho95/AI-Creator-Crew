package com.ssafy.aicc.artwork.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiComponentStatus;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ModerationDecision;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.storage.ArtworkImageInspector;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
public class ArtworkUploadCompletionTransaction {

	private static final Logger log = LoggerFactory.getLogger(ArtworkUploadCompletionTransaction.class);

	private static final int INITIAL_ANALYSIS_REVISION = 1;

	/**
	 * AI 를 끈 환경에서 잡에 남기는 모델 이름.
	 *
	 * <p>{@code ai_analysis_jobs} 한 줄만 보고도 <b>왜 검사 없이 통과했는지</b> 알 수 있어야 한다.
	 * {@code tagger_model} · {@code moderator_model} 이 {@code "disabled"} 면 모델이 돈 것이 아니라
	 * 운영자가 끈 것이다.
	 */
	private static final String DISABLED_MODEL = "disabled";

	private static final JsonNode SKIPPED_PAYLOAD = skippedPayload();

	private final ArtworkRepository artworkRepository;
	private final AiAnalysisJobRepository analysisJobRepository;
	private final boolean analysisEnabled;
	private final ApplicationEventPublisher events;

	public ArtworkUploadCompletionTransaction(
			ArtworkRepository artworkRepository,
			AiAnalysisJobRepository analysisJobRepository,
			@Value("${aicc.ai.enabled:false}") boolean analysisEnabled,
			ApplicationEventPublisher events
	) {
		this.artworkRepository = artworkRepository;
		this.analysisJobRepository = analysisJobRepository;
		this.analysisEnabled = analysisEnabled;
		this.events = events;
	}

	@Transactional
	public Artwork complete(long creatorId, long artworkId, ArtworkImageInspector.InspectedImage image,
			ArtworkImageKeys derivatives) {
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
		if (derivatives.isPresent()) {
			artwork.attachImageDerivatives(derivatives.thumbObjectKey(), derivatives.mediumObjectKey());
		}
		AiAnalysisJob job = analysisJobRepository.save(
				AiAnalysisJob.queue(artworkId, INITIAL_ANALYSIS_REVISION, UUID.randomUUID()));
		if (!analysisEnabled) {
			activateWithoutAnalysis(artwork, job);
		}
		return artwork;
	}

	/**
	 * AI 분석을 끈 환경에서 작품을 곧장 공개한다.
	 *
	 * <p><b>이 분기가 없으면 작품이 영원히 갇힌다.</b> 잡을 넣는 쪽은 {@code aicc.ai.enabled} 와
	 * 무관하게 늘 돌지만 꺼내는 쪽({@code AiAnalysisWorker})은
	 * {@code @ConditionalOnProperty(aicc.ai.enabled=true)} 라 빈 자체가 안 뜬다. 그래서 AI 를 끄면
	 * {@code ai_analysis_jobs} 가 {@code QUEUED} 로 쌓이고 작품은 {@code ANALYSIS_PENDING} 에
	 * 머문다 — 갤러리·투표·랭킹이 전부 {@code status = 'ACTIVE'} 를 보므로 아무 데도 안 나온다.
	 *
	 * <p><b>태그는 이미 있다.</b> 사용자가 업로드 1단계({@code POST /api/works})에서 고른 대표 화풍과
	 * 해시태그가 {@code TagSource.USER} 로 저장돼 있다. AI 는 그걸 덮어쓰는 쪽이지 처음 채우는 쪽이
	 * 아니므로, 꺼도 등록 화면과 갤러리가 빈 칸이 되지 않는다.
	 *
	 * <p><b>유해 검사는 하지 않은 것이다.</b> 모델 이름에 {@code disabled} 를 남기고 payload 에
	 * {@code skipped} 를 적어 나중에 가려낼 수 있게 한다. 이 경로는 <b>ML 없이 도는 로컬·데모용</b>
	 * 이고, 검사를 실제로 거치는 운영 경로는 {@code aicc.ai.enabled=true} + 관리자 검토다.
	 *
	 * <p>온체인 등록은 <b>여기서 일어나지 않는다.</b>
	 * {@code WorkRegistrationRequestTransaction} 이 대표 화풍 태그의 {@code source} 가
	 * {@code AI} 인 것만 후보로 잡기 때문이다(사용자가 스스로 정한 화풍을 체인에 박으면 안 된다).
	 * 이벤트는 그대로 쏜다 — 「분석 단계가 끝났다」는 신호는 경로와 무관하게 하나여야 한다.
	 */
	private void activateWithoutAnalysis(Artwork artwork, AiAnalysisJob job) {
		job.succeed(
				OffsetDateTime.now(Clock.systemUTC()),
				SKIPPED_PAYLOAD,
				null,
				null,
				AiComponentStatus.ok,
				null,
				AiComponentStatus.ok,
				ModerationDecision.allow,
				DISABLED_MODEL,
				DISABLED_MODEL,
				false,
				0
		);
		artwork.applyModeration(ArtworkStatus.ACTIVE);
		events.publishEvent(new ArtworkAnalysisCompletedEvent(artwork.getId()));
		log.info("AI analysis is disabled. Artwork published without tagging or moderation. artworkId={}",
				artwork.getId());
	}

	private static JsonNode skippedPayload() {
		ObjectNode payload = JsonNodeFactory.instance.objectNode();
		payload.put("skipped", true);
		payload.put("reason", "AI_ANALYSIS_DISABLED");
		return payload;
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
