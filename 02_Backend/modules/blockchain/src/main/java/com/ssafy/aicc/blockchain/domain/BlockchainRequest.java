package com.ssafy.aicc.blockchain.domain;

import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "blockchain_requests")
public class BlockchainRequest {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "request_id", nullable = false, length = 120, unique = true)
	private String requestId;

	@Enumerated(EnumType.STRING)
	@Column(name = "request_type", nullable = false, length = 40)
	private BlockchainRequestType requestType;

	@Enumerated(EnumType.STRING)
	@Column(name = "reference_type", nullable = false, length = 40)
	private BlockchainReferenceType referenceType;

	@Column(name = "reference_id", nullable = false, length = 120)
	private String referenceId;

	@Column(name = "canonical_payload", nullable = false, columnDefinition = "text")
	private String canonicalPayload;

	// V7_1은 고정 길이 char(64)다. columnDefinition은 DDL 생성용이라 ddl-auto=validate의 타입 비교에는
	// 영향이 없다. JdbcTypeCode로 CHAR을 지정해야 bpchar과 맞는다(votes.pair_token_hash와 같은 처리).
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "payload_hash", nullable = false, length = 64)
	private String payloadHash;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private BlockchainRequestStatus status;

	@Column(name = "final_attempt_id", unique = true)
	private Long finalAttemptId;

	@Column(name = "next_retry_at")
	private OffsetDateTime nextRetryAt;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	@Column(name = "completed_at")
	private OffsetDateTime completedAt;

	@Version
	@Column(nullable = false)
	private long version;

	protected BlockchainRequest() {
	}

	private BlockchainRequest(
			String requestId,
			BlockchainRequestType requestType,
			BlockchainReferenceType referenceType,
			String referenceId,
			String canonicalPayload,
			String payloadHash
	) {
		this.requestId = requireText(requestId, "requestId");
		this.requestType = requireValue(requestType, "requestType");
		this.referenceType = requireValue(referenceType, "referenceType");
		this.referenceId = requireText(referenceId, "referenceId");
		this.canonicalPayload = requireText(canonicalPayload, "canonicalPayload");
		this.payloadHash = requireText(payloadHash, "payloadHash");
		this.status = BlockchainRequestStatus.REQUESTED;
	}

	public static BlockchainRequest create(
			String requestId,
			BlockchainRequestType requestType,
			BlockchainReferenceType referenceType,
			String referenceId,
			String canonicalPayload,
			String payloadHash
	) {
		return new BlockchainRequest(
				requestId, requestType, referenceType, referenceId, canonicalPayload, payloadHash);
	}

	public Long getId() {
		return id;
	}

	public String getRequestId() {
		return requestId;
	}

	public BlockchainRequestType getRequestType() {
		return requestType;
	}

	public BlockchainReferenceType getReferenceType() {
		return referenceType;
	}

	public String getReferenceId() {
		return referenceId;
	}

	public String getCanonicalPayload() {
		return canonicalPayload;
	}

	public String getPayloadHash() {
		return payloadHash;
	}

	public BlockchainRequestStatus getStatus() {
		return status;
	}

	public Long getFinalAttemptId() {
		return finalAttemptId;
	}

	public OffsetDateTime getNextRetryAt() {
		return nextRetryAt;
	}

	public OffsetDateTime getCompletedAt() {
		return completedAt;
	}

	public long getVersion() {
		return version;
	}

	public void beginSubmission() {
		requireStatus(BlockchainRequestStatus.REQUESTED);
		this.status = BlockchainRequestStatus.SUBMITTING;
	}

	public void markSubmitted() {
		requireStatus(BlockchainRequestStatus.SUBMITTING);
		this.status = BlockchainRequestStatus.SUBMITTED;
	}

	public void markRejected(OffsetDateTime completedAt) {
		requireStatus(BlockchainRequestStatus.SUBMITTING);
		this.status = BlockchainRequestStatus.REJECTED;
		this.completedAt = requireValue(completedAt, "completedAt");
	}

	public void markUnknown() {
		requireStatus(BlockchainRequestStatus.SUBMITTING);
		this.status = BlockchainRequestStatus.UNKNOWN;
	}

	public void markConfirming() {
		if (status != BlockchainRequestStatus.SUBMITTED && status != BlockchainRequestStatus.CONFIRMING) {
			throw new IllegalStateException(
					"blockchain request status must be SUBMITTED or CONFIRMING but was " + status);
		}
		this.status = BlockchainRequestStatus.CONFIRMING;
	}

	public void markConfirmed(Long finalAttemptId, OffsetDateTime completedAt) {
		markConfirming();
		this.finalAttemptId = requireValue(finalAttemptId, "finalAttemptId");
		this.completedAt = requireValue(completedAt, "completedAt");
		this.nextRetryAt = null;
		this.status = BlockchainRequestStatus.CONFIRMED;
	}

	public void markVoided(OffsetDateTime completedAt) {
		if (status != BlockchainRequestStatus.SUBMITTED && status != BlockchainRequestStatus.CONFIRMING) {
			throw new IllegalStateException(
					"blockchain request status must be SUBMITTED or CONFIRMING but was " + status);
		}
		this.completedAt = requireValue(completedAt, "completedAt");
		this.nextRetryAt = null;
		this.status = BlockchainRequestStatus.VOIDED;
	}

	private void requireStatus(BlockchainRequestStatus expected) {
		if (status != expected) {
			throw new IllegalStateException(
					"blockchain request status must be " + expected + " but was " + status);
		}
	}

	private static String requireText(String value, String field) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(field + " must not be blank");
		}
		return value;
	}

	private static <T> T requireValue(T value, String field) {
		if (value == null) {
			throw new IllegalArgumentException(field + " must not be null");
		}
		return value;
	}
}
