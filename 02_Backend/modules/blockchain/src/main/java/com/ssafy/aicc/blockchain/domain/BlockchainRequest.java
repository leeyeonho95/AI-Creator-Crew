package com.ssafy.aicc.blockchain.domain;

import java.time.OffsetDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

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

	// V8_1에서 char(64)의 blank padding 문제를 피하려고 varchar(64)로 변경했다.
	// 길이·형식은 ck_blockchain_requests_payload_hash가 지킨다.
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

	/**
	 * 거절된 요청을 다시 보낼 수 있는 상태로 되돌린다. <b>소급 지급 전용이다.</b>
	 *
	 * <p>제출 경로를 따로 만들지 않기 위해 있다. {@code REQUESTED} 로 돌려놓으면
	 * {@code BlockchainSubmissionTransaction.prepare*} 가 평소처럼 집어 간다.
	 *
	 * <p>{@code UNKNOWN} 은 <b>받지 않는다.</b> listener 에 닿지 못한 것과 닿았는데 응답을
	 * 못 받은 것이 섞여 있어, 재전송하면 이미 체인에 올라간 트랜잭션을 두 번 보낼 수 있다
	 * (`blockchain-client-design.md` 의 결정과 같다). 되살릴 대상은 <b>체인이 거절했다는
	 * 것이 확인된</b> {@code REJECTED} 뿐이다.
	 *
	 * <p>이중 지급은 컨트랙트가 막는다 — {@code rewardedSessions} 와 {@code accruedSettled}
	 * 가 같은 청구를 두 번 지급하지 않는다. 그래도 여기서 상태를 좁히는 것은, 막히는 것과
	 * 애초에 보내지 않는 것이 다르기 때문이다.
	 */
	public void reopen() {
		requireStatus(BlockchainRequestStatus.REJECTED);
		this.status = BlockchainRequestStatus.REQUESTED;
		this.completedAt = null;
		this.nextRetryAt = null;
	}

	/**
	 * 멘토링 지급·반환의 운영 재처리(6단계 정책 9). {@code REJECTED}·{@code VOIDED} 로 끝난 요청을 다시 보낼 수 있는 상태로
	 * 되돌린다. <b>부르는 쪽이 체인에서 에스크로가 아직 잠겨 있음(Requested)을 먼저 확인해야 한다</b> — 그 확인 없이는 부르지
	 * 않는다. 다음 제출은 같은 요청의 새 시도(attempt)로 나가고 이전 시도 기록은 남는다. {@code UNKNOWN} 은 받지 않는다.
	 */
	public void reopenAfterChainCheck() {
		if (status != BlockchainRequestStatus.REJECTED && status != BlockchainRequestStatus.VOIDED) {
			throw new IllegalStateException(
					"blockchain request status must be REJECTED or VOIDED but was " + status);
		}
		this.status = BlockchainRequestStatus.REQUESTED;
		this.completedAt = null;
		this.nextRetryAt = null;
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
