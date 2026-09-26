package com.ssafy.aicc.artwork.domain;

import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 관리자 검수 결정 한 건(SC-30).
 *
 * <p>작품 하나에 결정은 하나다. 번복은 이 행을 갱신하는 것이지 쌓는 것이 아니다 —
 * 쌓으면 화면이 어느 것을 최종으로 볼지 매번 정해야 한다. 그래서 {@code artwork_id} 가 PK 다.
 */
@Entity
@Table(name = "artwork_review_decisions", schema = "artwork")
public class ArtworkReviewDecision {

	@Id
	@Column(name = "artwork_id")
	private Long artworkId;

	@Column(name = "admin_id", nullable = false)
	private Long adminId;

	@Column(nullable = false)
	private boolean approved;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private RejectReason reason;

	@Column(nullable = false, length = 500)
	private String note;

	@CreationTimestamp
	@Column(name = "decided_at", nullable = false)
	private OffsetDateTime decidedAt;

	protected ArtworkReviewDecision() {
	}

	private ArtworkReviewDecision(Long artworkId, Long adminId, boolean approved, RejectReason reason, String note) {
		this.artworkId = artworkId;
		this.adminId = adminId;
		this.approved = approved;
		this.reason = reason;
		this.note = note == null ? "" : note;
	}

	public static ArtworkReviewDecision approve(Long artworkId, Long adminId, String note) {
		return new ArtworkReviewDecision(artworkId, adminId, true, null, note);
	}

	/** 반려에는 사유가 반드시 있다. 이유 없는 반려는 창작자에게 보낼 말이 없다. */
	public static ArtworkReviewDecision reject(Long artworkId, Long adminId, RejectReason reason, String note) {
		if (reason == null) {
			throw new IllegalArgumentException("reason is required when rejecting");
		}
		return new ArtworkReviewDecision(artworkId, adminId, false, reason, note);
	}

	public Long getArtworkId() {
		return artworkId;
	}

	public boolean isApproved() {
		return approved;
	}

	public RejectReason getReason() {
		return reason;
	}

	public String getNote() {
		return note;
	}

	public OffsetDateTime getDecidedAt() {
		return decidedAt;
	}
}
