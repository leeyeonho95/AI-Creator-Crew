package com.ssafy.aicc.evaluation.domain;

import java.time.Instant;

import com.ssafy.aicc.evaluation.rating.RatingState;
import com.ssafy.aicc.evaluation.rating.RatingUpdate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 작품별 현재 Rating. 첫 경기 트랜잭션에서 지연 생성하고 갱신은 항상 {@code SELECT ... FOR UPDATE} 잠금 안에서 한다.
 * 낙관적 잠금 컬럼을 두지 않는 이유는 잠금 방식을 하나로 통일하기 위해서다.
 */
@Entity
@Table(name = "artwork_ratings", schema = "evaluation")
public class ArtworkRating {

	@Id
	@Column(name = "artwork_id", nullable = false, updatable = false)
	private Long artworkId;

	@Column(name = "rating_milli", nullable = false)
	private long ratingMilli;

	@Column(nullable = false)
	private long wins;

	@Column(nullable = false)
	private long losses;

	@Column(name = "comparison_count", nullable = false)
	private long comparisonCount;

	@Column(name = "algorithm_version", nullable = false, length = 50)
	private String algorithmVersion;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected ArtworkRating() {
	}

	/** 계산에 넘길 현재 상태. */
	public RatingState toState() {
		return new RatingState(ratingMilli, comparisonCount);
	}

	/** 이 작품이 이겼을 때 적용한다. */
	public void applyWin(RatingUpdate update, String algorithmVersion, Instant now) {
		apply(update, algorithmVersion, now);
		this.wins += 1;
	}

	/** 이 작품이 졌을 때 적용한다. */
	public void applyLoss(RatingUpdate update, String algorithmVersion, Instant now) {
		apply(update, algorithmVersion, now);
		this.losses += 1;
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public long getRatingMilli() {
		return ratingMilli;
	}

	public long getWins() {
		return wins;
	}

	public long getLosses() {
		return losses;
	}

	public long getComparisonCount() {
		return comparisonCount;
	}

	public String getAlgorithmVersion() {
		return algorithmVersion;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	private void apply(RatingUpdate update, String algorithmVersion, Instant now) {
		if (update == null || now == null) {
			throw new IllegalArgumentException("update and now must not be null");
		}
		if (update.ratingBeforeMilli() != ratingMilli) {
			throw new IllegalStateException("rating changed since the update was calculated: expected "
					+ update.ratingBeforeMilli() + " but was " + ratingMilli);
		}
		if (update.matchCountBefore() != comparisonCount) {
			throw new IllegalStateException("match count changed since the update was calculated");
		}
		this.ratingMilli = update.ratingAfterMilli();
		this.comparisonCount += 1;
		this.algorithmVersion = algorithmVersion;
		this.updatedAt = now;
	}
}
