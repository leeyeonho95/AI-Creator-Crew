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
