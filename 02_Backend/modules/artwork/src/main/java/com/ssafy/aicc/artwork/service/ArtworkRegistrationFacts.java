package com.ssafy.aicc.artwork.service;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus;
import com.ssafy.aicc.artwork.domain.AiComponentStatus;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkOrigin;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.ModerationDecision;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;

/**
 * 작품 출처 화면과 온체인 작품 등록 판정이 읽는 작품 사실(MSA 3c). Blockchain 쪽 코드(app)는 작품·분석 잡·태그
 * 엔티티를 직접 읽지 않고 이 요약만 받는다. 판정 규칙(지갑·관리자 승인과 합치는 것)은 부른 쪽에 남는다 — 그 재료가
 * Artwork 밖에 있기 때문이다.
 */
@Service
public class ArtworkRegistrationFacts {

	private final ArtworkRepository artworks;
	private final AiAnalysisJobRepository analysisJobs;
	private final ArtworkTagRepository artworkTags;

	ArtworkRegistrationFacts(ArtworkRepository artworks, AiAnalysisJobRepository analysisJobs,
			ArtworkTagRepository artworkTags) {
		this.artworks = artworks;
		this.analysisJobs = analysisJobs;
		this.artworkTags = artworkTags;
	}

	@Transactional(readOnly = true)
	public Optional<Facts> find(long artworkId) {
		return artworks.findById(artworkId).map(this::facts);
	}

	/**
	 * 작품 행을 잠그고 읽는다. 등록 요청 스냅샷을 만드는 동안 작품이 바뀌지 않게 부른 쪽 트랜잭션 안에서만 쓴다.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<Facts> lockAndFind(long artworkId) {
		return artworks.findByIdForUpdate(artworkId).map(this::facts);
	}

	private Facts facts(Artwork artwork) {
		AiAnalysisJob job = analysisJobs.findTopByArtworkIdOrderByRevisionDesc(artwork.getId()).orElse(null);
		boolean analysisUsable = job != null
				&& job.getStatus() == AiAnalysisJobStatus.SUCCEEDED
				&& job.getTaggingStatus() == AiComponentStatus.ok
				&& Boolean.FALSE.equals(job.getMockResult());
		boolean modelAllowed = job != null
				&& job.getModerationStatus() == AiComponentStatus.ok
				&& job.getModerationDecision() == ModerationDecision.allow;
		List<Long> aiPrimaryStyles = artworkTags.findAllByIdArtworkId(artwork.getId()).stream()
				.filter(ArtworkTag::isPrimaryStyle)
				.filter(link -> link.getSource() == TagSource.AI)
				.filter(link -> link.getTag().getCategory() == TagCategory.STYLE)
				.map(link -> link.getTag().getId())
				.toList();
		return new Facts(artwork.getId(), artwork.getCreatorId(), artwork.getStatus() == ArtworkStatus.ACTIVE,
				artwork.isHidden(), artwork.getOrigin(), artwork.getImageKeccak256Hash(), artwork.getOnchainWorkId(),
				artwork.getOnchainConfirmedAt(), analysisUsable, modelAllowed, aiPrimaryStyles);
	}

	/**
	 * @param analysisUsable      최신 분석 잡이 성공했고 태깅이 정상이며 모의 결과가 아니다
	 * @param moderationAllowedByModel 최신 분석 잡의 유해 판정기가 통과시켰다. 사람의 승인은 여기 없다(Admin 소유)
	 * @param aiPrimaryStyleIds   AI 가 정한 대표 화풍(STYLE) 태그. 정상이면 하나다
	 */
	public record Facts(
			long artworkId,
			Long creatorId,
			boolean active,
			boolean hidden,
			ArtworkOrigin origin,
			String imageKeccak256Hash,
			BigInteger onchainWorkId,
			OffsetDateTime onchainConfirmedAt,
			boolean analysisUsable,
			boolean moderationAllowedByModel,
			List<Long> aiPrimaryStyleIds
	) {

		public Facts {
			aiPrimaryStyleIds = List.copyOf(aiPrimaryStyleIds);
		}

		/** 공개된(ACTIVE 이고 숨기지 않은) 작품인가 */
		public boolean publiclyVisible() {
			return active && !hidden;
		}
	}
}
