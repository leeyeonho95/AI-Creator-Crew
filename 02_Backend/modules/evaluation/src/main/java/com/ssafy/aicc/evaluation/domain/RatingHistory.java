package com.ssafy.aicc.evaluation.domain;

import java.time.Instant;

import com.ssafy.aicc.evaluation.rating.RatingUpdate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 한 투표가 한 작품에 실제로 적용한 Rating 변화. 재계산 검증이 K 선택 근거까지 확인할 수 있도록
 * 적용한 K와 이전 경기 수를 함께 남긴다.
 */
@Entity
@Table(name = "rating_history", schema = "evaluation")
public class RatingHistory {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "vote_id", nullable = false, updatable = false)
	private Long voteId;

	@Column(name = "artwork_id", nullable = false, updatable = false)
	private Long artworkId;

	@Column(name = "rating_before_milli", nullable = false, updatable = false)
	private long ratingBeforeMilli;

	@Column(name = "rating_after_milli", nullable = false, updatable = false)
	private long ratingAfterMilli;

	@Column(name = "rating_delta_milli", nullable = false, updatable = false)
	private long ratingDeltaMilli;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10, updatable = false)
	private RatingOutcome outcome;

	@Column(name = "k_factor_milli", nullable = false, updatable = false)
	private int kFactorMilli;

	@Column(name = "match_count_before", nullable = false, updatable = false)
	private long matchCountBefore;

	@Column(name = "algorithm_version", nullable = false, length = 50, updatable = false)
	private String algorithmVersion;

	@Column(name = "processing_sequence", nullable = false, updatable = false)
	private long processingSequence;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected RatingHistory() {
	}

	private RatingHistory(
			Long voteId,
			Long artworkId,
			RatingUpdate update,
			RatingOutcome outcome,
			String algorithmVersion,
			long processingSequence,
			Instant createdAt
	) {
		if (voteId == null || voteId <= 0 || artworkId == null || artworkId <= 0) {
			throw new IllegalArgumentException("voteId and artworkId must be positive");
		}
		if (update == null || outcome == null || createdAt == null) {
			throw new IllegalArgumentException("update, outcome and createdAt must not be null");
		}
		if (algorithmVersion == null || algorithmVersion.isBlank()) {
			throw new IllegalArgumentException("algorithmVersion must not be blank");
		}
		if (processingSequence <= 0) {
			throw new IllegalArgumentException("processingSequence must be positive");
		}
		this.voteId = voteId;
		this.artworkId = artworkId;
		this.ratingBeforeMilli = update.ratingBeforeMilli();
		this.ratingAfterMilli = update.ratingAfterMilli();
		this.ratingDeltaMilli = update.ratingDeltaMilli();
		this.outcome = outcome;
		this.kFactorMilli = Math.toIntExact(update.kFactorMilli());
		this.matchCountBefore = update.matchCountBefore();
		this.algorithmVersion = algorithmVersion;
		this.processingSequence = processingSequence;
		this.createdAt = createdAt;
	}

	public static RatingHistory of(
			long voteId,
			long artworkId,
			RatingUpdate update,
			RatingOutcome outcome,
			String algorithmVersion,
			long processingSequence,
			Instant createdAt
	) {
		return new RatingHistory(voteId, artworkId, update, outcome, algorithmVersion, processingSequence, createdAt);
	}

	public Long getId() {
		return id;
	}

	public Long getVoteId() {
		return voteId;
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public long getRatingBeforeMilli() {
		return ratingBeforeMilli;
	}

	public long getRatingAfterMilli() {
		return ratingAfterMilli;
	}

	public long getRatingDeltaMilli() {
		return ratingDeltaMilli;
	}

	public RatingOutcome getOutcome() {
		return outcome;
	}

	public int getKFactorMilli() {
		return kFactorMilli;
	}

	public long getMatchCountBefore() {
		return matchCountBefore;
	}

	public String getAlgorithmVersion() {
		return algorithmVersion;
	}

	public long getProcessingSequence() {
		return processingSequence;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
