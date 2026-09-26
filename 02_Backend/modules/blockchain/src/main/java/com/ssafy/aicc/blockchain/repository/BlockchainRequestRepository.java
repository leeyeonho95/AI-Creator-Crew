package com.ssafy.aicc.blockchain.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

public interface BlockchainRequestRepository extends JpaRepository<BlockchainRequest, Long> {

	@Modifying
	@Query(value = """
			INSERT INTO blockchain_requests (
			    request_id,
			    request_type,
			    reference_type,
			    reference_id,
			    canonical_payload,
			    payload_hash,
			    status
			) VALUES (
			    :requestId,
			    :requestType,
			    :referenceType,
			    :referenceId,
			    :canonicalPayload,
			    :payloadHash,
			    'REQUESTED'
			)
			ON CONFLICT DO NOTHING
			""", nativeQuery = true)
	int insertRequestedIfAbsent(
			@Param("requestId") String requestId,
			@Param("requestType") String requestType,
			@Param("referenceType") String referenceType,
			@Param("referenceId") String referenceId,
			@Param("canonicalPayload") String canonicalPayload,
			@Param("payloadHash") String payloadHash
	);

	Optional<BlockchainRequest> findByRequestId(String requestId);

	List<BlockchainRequest> findByRequestIdIn(Collection<String> requestIds);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT request FROM BlockchainRequest request WHERE request.requestId = :requestId")
	Optional<BlockchainRequest> findByRequestIdForUpdate(@Param("requestId") String requestId);

	Optional<BlockchainRequest> findByRequestTypeAndReferenceTypeAndReferenceId(
			BlockchainRequestType requestType,
			BlockchainReferenceType referenceType,
			String referenceId
	);

	@Query("""
			SELECT request.requestId
			FROM BlockchainRequest request
			WHERE request.status IN :statuses
			  AND (request.nextRetryAt IS NULL OR request.nextRetryAt <= :now)
			ORDER BY request.updatedAt ASC
			""")
	List<String> findReceiptPollCandidates(
			@Param("statuses") Collection<BlockchainRequestStatus> statuses,
			@Param("now") OffsetDateTime now,
			Pageable pageable
	);

	@Query("""
			SELECT request.requestId
			FROM BlockchainRequest request
			WHERE request.requestType = com.ssafy.aicc.blockchain.domain.BlockchainRequestType.WORK_REGISTRATION
			  AND request.referenceType = com.ssafy.aicc.blockchain.domain.BlockchainReferenceType.ARTWORK
			  AND request.status = com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus.REQUESTED
			ORDER BY request.createdAt ASC
			""")
	List<String> findWorkRegistrationSubmissionCandidates(Pageable pageable);

	@Query("""
			SELECT request.requestId
			FROM BlockchainRequest request
			WHERE request.requestType = com.ssafy.aicc.blockchain.domain.BlockchainRequestType.MENTORING_RELEASE
			  AND request.referenceType = com.ssafy.aicc.blockchain.domain.BlockchainReferenceType.MENTORING_ESCROW
			  AND request.status = com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus.REQUESTED
			ORDER BY request.createdAt ASC
			""")
	List<String> findMentoringReleaseSubmissionCandidates(Pageable pageable);

	@Query("""
			SELECT request.requestId FROM BlockchainRequest request
			WHERE request.requestType = com.ssafy.aicc.blockchain.domain.BlockchainRequestType.MENTORING_REFUND
			  AND request.referenceType = com.ssafy.aicc.blockchain.domain.BlockchainReferenceType.MENTORING_ESCROW
			  AND request.status = com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus.REQUESTED
			ORDER BY request.createdAt ASC
			""")
	List<String> findMentoringRefundSubmissionCandidates(Pageable pageable);

	/**
	 * 소급 지급 대상. <b>마지막 시도의 {@code error_code} 로 좁힌다.</b>
	 *
	 * <p>거절 사유를 가리지 않으면 정말로 잘못된 요청까지 되살아난다. 서명 키 사고는
	 * {@code VALIDATION_ERROR} 로 기록됐고(§4.3), 한도에 걸린 건은
	 * {@code DAILY_CAP_EXCEEDED} 라 다음 날 다시 보내면 된다. 그 둘만 고른다.
	 *
	 * <p>{@code error_code} 는 요청이 아니라 <b>시도</b>에 있어서 JPQL 로는 표현이 길어진다.
	 * 마지막 시도 하나만 보면 되므로 native 로 둔다.
	 */
	@Query(value = """
			SELECT request.request_id
			  FROM blockchain_requests request
			  JOIN LATERAL (
			      SELECT attempt.error_code
			        FROM blockchain_transaction_attempts attempt
			       WHERE attempt.blockchain_request_id = request.id
			       ORDER BY attempt.attempt_no DESC
			       LIMIT 1
			  ) last_attempt ON true
			 WHERE request.request_type = :requestType
			   AND request.status = 'REJECTED'
			   AND last_attempt.error_code IN (:errorCodes)
			 ORDER BY request.created_at ASC
			 LIMIT :limit
			""", nativeQuery = true)
	List<String> findBackfillCandidates(
			@Param("requestType") String requestType,
			@Param("errorCodes") Collection<String> errorCodes,
			@Param("limit") int limit
	);

	@Modifying
	@Query("""
			UPDATE BlockchainRequest request
			SET request.nextRetryAt = :nextRetryAt
			WHERE request.requestId = :requestId
			  AND request.status IN :statuses
			  AND (request.nextRetryAt IS NULL OR request.nextRetryAt <= :now)
			""")
	int reserveReceiptPoll(
			@Param("requestId") String requestId,
			@Param("statuses") Collection<BlockchainRequestStatus> statuses,
			@Param("now") OffsetDateTime now,
			@Param("nextRetryAt") OffsetDateTime nextRetryAt
	);
}
