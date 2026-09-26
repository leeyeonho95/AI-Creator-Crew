package com.ssafy.aicc.artwork.registration;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.review.ArtworkReviewRecords;
import com.ssafy.aicc.artwork.service.ArtworkRegistrationFacts;
import com.ssafy.aicc.artwork.service.ArtworkRegistrationFacts.Facts;
import com.ssafy.aicc.artwork.service.PreparedArtworkProvenance;

/**
 * 온체인 작품 등록 요청을 만들지 판정한다 — Artwork 소유(6단계 정책 1). 작품 사실({@link ArtworkRegistrationFacts}), 관리자
 * 검수 승인({@link ArtworkReviewRecords}, 결정 #34), 창작자 지갑(창작자 읽기 모델 {@code creator_profiles.wallet_address}, V50)이
 * 모두 Artwork 안에 있다. 전에는 app 이 Identity 사용자 표를 읽어 지갑을 합쳤다.
 */
@Component
public class WorkRegistrationRequestTransaction {
	private final ArtworkRegistrationFacts artworks;
	private final JdbcClient jdbc;
	private final ArtworkReviewRecords reviewDecisions;

	public WorkRegistrationRequestTransaction(
			ArtworkRegistrationFacts artworks,
			JdbcClient jdbc,
			ArtworkReviewRecords reviewDecisions
	) {
		this.artworks = artworks;
		this.jdbc = jdbc;
		this.reviewDecisions = reviewDecisions;
	}

	@Transactional(readOnly = true)
	public boolean isEligible(long artworkId) {
		return candidate(artworks.find(artworkId).orElse(null)).isPresent();
	}

	@Transactional
	public Optional<WorkRegistrationRequest> prepareRegistrationRequest(PreparedArtworkProvenance provenance) {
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
		// 창작자의 계정 상태는 보지 않는다. 지갑만 본다. 지갑 연결 이벤트가 아직 안 왔으면 비어 있고, 재확인 worker 가 다시 본다
		String walletAddress = jdbc.sql("SELECT wallet_address FROM creator_profiles WHERE user_id = :userId")
				.param("userId", artwork.creatorId())
				.query(String.class)
				.optional()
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
		return reviewDecisions.approvedByAdmin(artwork.artworkId());
	}

	private record RegistrationCandidate(int styleId, String walletAddress) {
	}
}
