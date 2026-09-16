package com.ssafy.aicc.blockchain.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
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

	Optional<BlockchainRequest> findByRequestTypeAndReferenceTypeAndReferenceId(
			BlockchainRequestType requestType,
			BlockchainReferenceType referenceType,
			String referenceId
	);
}
