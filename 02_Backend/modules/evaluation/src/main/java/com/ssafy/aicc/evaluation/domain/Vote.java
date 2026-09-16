package com.ssafy.aicc.evaluation.domain;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 제출된 투표. 불변 사건이므로 갱신 메서드와 `updated_at`이 없다.
 *
 * <p>{@code artworkAId}/{@code artworkBId}는 화면에 보인 좌우 순서 그대로다. 공개 로그와 Merkle leaf로
 * 내보낼 때 작은 ID를 A로 정규화하고 선택도 다시 계산한다(설계 문서 5.4절).
 */
@Entity
@Table(name = "votes")
public class Vote {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "play_session_id", nullable = false, updatable = false)
	private Long playSessionId;

	@Column(name = "voter_id", nullable = false, updatable = false)
	private Long voterId;

	@Column(name = "style_tag_id", nullable = false, updatable = false)
	private Long styleTagId;

	@Column(name = "artwork_a_id", nullable = false, updatable = false)
	private Long artworkAId;

	@Column(name = "artwork_b_id", nullable = false, updatable = false)
	private Long artworkBId;

	@Column(name = "selected_artwork_id", updatable = false)
	private Long selectedArtworkId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20, updatable = false)
	private VoteResult result;

	// V6은 고정 길이 char(64)다. 기본 varchar 매핑이면 ddl-auto=validate가 타입 불일치로 실패한다.
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "pair_token_hash", nullable = false, length = 64, updatable = false)
	private String pairTokenHash;

	@Column(name = "processing_sequence", updatable = false)
	private Long processingSequence;

	@Column(name = "response_time_ms", updatable = false)
	private Integer responseTimeMs;

	@Column(name = "gold_standard", nullable = false, updatable = false)
	private boolean goldStandard;

	@Column(name = "voted_at", nullable = false, updatable = false)
	private Instant votedAt;

	protected Vote() {
	}

	private Vote(
			Long playSessionId,
			Long voterId,
			Long styleTagId,
			Long artworkAId,
			Long artworkBId,
			Long selectedArtworkId,
			String pairTokenHash,
			Long processingSequence,
			Integer responseTimeMs,
			boolean goldStandard,
			Instant votedAt
	) {
		this.playSessionId = requirePositive(playSessionId, "playSessionId");
		this.voterId = requirePositive(voterId, "voterId");
		this.styleTagId = requirePositive(styleTagId, "styleTagId");
		this.artworkAId = requirePositive(artworkAId, "artworkAId");
		this.artworkBId = requirePositive(artworkBId, "artworkBId");
		if (this.artworkAId.equals(this.artworkBId)) {
			throw new IllegalArgumentException("a vote must compare two different artworks");
		}
		if (selectedArtworkId == null
				|| (!selectedArtworkId.equals(artworkAId) && !selectedArtworkId.equals(artworkBId))) {
			throw new IllegalArgumentException("selectedArtworkId must be one of the pair");
		}
		this.selectedArtworkId = selectedArtworkId;
		this.result = VoteResult.SELECTED;
		this.pairTokenHash = requireTokenHash(pairTokenHash);
		this.processingSequence = requirePositive(processingSequence, "processingSequence");
		this.responseTimeMs = requireResponseTime(responseTimeMs);
		this.goldStandard = goldStandard;
		this.votedAt = requireNonNull(votedAt, "votedAt");
	}

	/**
	 * 두 작품 중 하나를 고른 투표.
	 *
	 * @param artworkAId 화면 왼쪽, {@code artworkBId} 화면 오른쪽
	 * @param pairTokenHash 원문 pairId의 SHA-256 hex. 원문은 저장하지 않는다
	 */
	public static Vote selected(
			long playSessionId,
			long voterId,
			long styleTagId,
			long artworkAId,
			long artworkBId,
			long selectedArtworkId,
			String pairTokenHash,
			long processingSequence,
			Integer responseTimeMs,
			boolean goldStandard,
			Instant votedAt
	) {
		return new Vote(playSessionId, voterId, styleTagId, artworkAId, artworkBId, selectedArtworkId,
				pairTokenHash, processingSequence, responseTimeMs, goldStandard, votedAt);
	}

	/** 선택되지 않은 쪽. */
	public long loserArtworkId() {
		return selectedArtworkId.equals(artworkAId) ? artworkBId : artworkAId;
	}

	public Long getId() {
		return id;
	}

	public Long getPlaySessionId() {
		return playSessionId;
	}

	public Long getVoterId() {
		return voterId;
	}

	public Long getStyleTagId() {
		return styleTagId;
	}

	public Long getArtworkAId() {
		return artworkAId;
	}

	public Long getArtworkBId() {
		return artworkBId;
	}

	public Long getSelectedArtworkId() {
		return selectedArtworkId;
	}

	public VoteResult getResult() {
		return result;
	}

	public String getPairTokenHash() {
		return pairTokenHash;
	}

	public Long getProcessingSequence() {
		return processingSequence;
	}

	public Integer getResponseTimeMs() {
		return responseTimeMs;
	}

	public boolean isGoldStandard() {
		return goldStandard;
	}

	public Instant getVotedAt() {
		return votedAt;
	}

	private static String requireTokenHash(String pairTokenHash) {
		if (pairTokenHash == null || !pairTokenHash.matches("^[0-9a-f]{64}$")) {
			throw new IllegalArgumentException("pairTokenHash must be 64 lowercase hex characters");
		}
		return pairTokenHash;
	}

	private static Integer requireResponseTime(Integer responseTimeMs) {
		if (responseTimeMs != null && responseTimeMs < 0) {
			throw new IllegalArgumentException("responseTimeMs must not be negative");
		}
		return responseTimeMs;
	}

	private static Long requirePositive(Long value, String field) {
		if (value == null || value <= 0) {
			throw new IllegalArgumentException(field + " must be positive");
		}
		return value;
	}

	private static <T> T requireNonNull(T value, String field) {
		if (value == null) {
			throw new IllegalArgumentException(field + " must not be null");
		}
		return value;
	}
}
