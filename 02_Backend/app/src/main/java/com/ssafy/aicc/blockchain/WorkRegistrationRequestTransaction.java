package com.ssafy.aicc.blockchain;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.admin.domain.ArtworkReviewDecision;
import com.ssafy.aicc.admin.repository.ArtworkReviewDecisionRepository;
import com.ssafy.aicc.artwork.service.ArtworkRegistrationFacts;
import com.ssafy.aicc.artwork.service.ArtworkRegistrationFacts.Facts;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;
import com.ssafy.aicc.blockchain.remote.WorkRegistrationRequest;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;

/**
 * 온체인 작품 등록 요청을 만들지 판정한다. 작품 쪽 사실은 Artwork 가 준 요약({@link ArtworkRegistrationFacts})만
 * 읽고(MSA 3c), 관리자 승인(Admin)·지갑(Identity)과 여기서 합친다.
 */
@Component
public class WorkRegistrationRequestTransaction {
	private final ArtworkRegistrationFacts artworks;
	private final CurrentUserQueryService users;
	private final ArtworkReviewDecisionRepository reviewDecisions;

	public WorkRegistrationRequestTransaction(
			ArtworkRegistrationFacts artworks,
			CurrentUserQueryService users,
			ArtworkReviewDecisionRepository reviewDecisions
	) {
		this.artworks = artworks;
		this.users = users;
		this.reviewDecisions = reviewDecisions;
	}

	@Transactional(readOnly = true)
	public boolean isEligible(long artworkId) {
		return candidate(artworks.find(artworkId).orElse(null)).isPresent();
	}

	@Transactional
	public Optional<WorkRegistrationRequest> prepareRequestSnapshot(PreparedArtworkProvenance provenance) {
		// Return an immutable snapshot; remote callers send it after this transaction commits.
		return request(provenance);
	}

	private Optional<WorkRegistrationRequest> request(PreparedArtworkProvenance provenance) {
		Facts artwork = artworks.lockAndFind(provenance.artworkId()).orElse(null);
		Optional<RegistrationCandidate> found = candidate(artwork);
		if (found.isEmpty()) return Optional.empty();
		RegistrationCandidate candidate = found.get();
		if (artwork == null
				|| artwork.creatorId() == null || artwork.creatorId() != provenance.creatorId()
				|| artwork.origin() != provenance.origin()
				|| !provenance.contentHash().equals(artwork.imageKeccak256Hash())) {
			throw new IllegalStateException("artwork changed while preparing work registration");
		}
		return Optional.of(new WorkRegistrationRequest(
				artwork.artworkId(), candidate.styleId(), provenance.contentHash(),
				provenance.metadataHash(), provenance.origin().name(), candidate.walletAddress(),
				provenance.metadataUri()));
	}

	private Optional<RegistrationCandidate> candidate(Facts artwork) {
		if (artwork == null || !artwork.publiclyVisible() || artwork.onchainWorkId() != null) {
			return Optional.empty();
		}
		if (!artwork.analysisUsable() || !moderationCleared(artwork)) {
			return Optional.empty();
		}
		List<Long> primaryStyles = artwork.aiPrimaryStyleIds();
		if (primaryStyles.size() != 1) return Optional.empty();
		long styleId = primaryStyles.get(0);
		if (styleId > 255) {
			throw new IllegalStateException("AI primary style id exceeds WorkRegistry uint8 range");
		}
		// 창작자의 계정 상태는 보지 않는다. 지갑만 본다.
		String walletAddress = users.findUser(artwork.creatorId())
				.map(CurrentUserResult::walletAddress)
				.orElse(null);
		if (walletAddress == null || walletAddress.isBlank()) {
			return Optional.empty();
		}
		return Optional.of(new RegistrationCandidate((int) styleId, walletAddress));
	}

	/**
	 * 유해 판정을 통과했는가. <b>모델이 통과시켰거나, 사람이 통과시켰거나.</b>
	 *
	 * <p>모델 판정만 조건으로 두면 <b>배포 환경에서 아무것도 등록되지 않는다.</b> 기본값인
	 * {@code TAG_ENGINE=clip} 에는 유해 판정기가 없어 ML 이 늘
	 * {@code moderation.status=failed}·{@code decision=review} 를 돌려주고, 작품은 전부
	 * {@code REVIEW_NEEDED} 로 간다. 관리자가 승인해 {@code ACTIVE} 가 돼도 잡의 moderation 칸은
	 * 그대로 {@code failed/review} 다 — 사람이 승인한 것은 <b>작품</b>이지 잡이 아니다.
	 *
	 * <p>잡의 칸을 {@code ok/allow} 로 덮어쓰지 않는 이유가 여기 있다. 그러면 모델이 실제로 무엇을
	 * 말했는지가 사라지고, 나중에 「이 작품은 모델이 통과시킨 것인가 사람이 통과시킨 것인가」를
	 * 물을 수 없게 된다. 두 근거를 <b>따로 두고 여기서 합친다.</b>
	 *
	 * <p>{@code ai-analysis-integration-design.md} 18.1 이 「관리자 수동 검토가 구현되면 등록 조건을
	 * 후속 설계한다」고 남겨 둔 자리다({@code work-registry-design.md} 18.1).
	 */
	private boolean moderationCleared(Facts artwork) {
		if (artwork.moderationAllowedByModel()) {
			return true;
		}
		return reviewDecisions.findById(artwork.artworkId())
				.filter(ArtworkReviewDecision::isApproved)
				.isPresent();
	}

	private record RegistrationCandidate(int styleId, String walletAddress) {
	}
}
