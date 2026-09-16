package com.ssafy.aicc.blockchain.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;

public interface BlockchainRequestRepository extends JpaRepository<BlockchainRequest, Long> {

	Optional<BlockchainRequest> findByRequestId(String requestId);

	Optional<BlockchainRequest> findByRequestTypeAndReferenceTypeAndReferenceId(
			BlockchainRequestType requestType,
			BlockchainReferenceType referenceType,
			String referenceId
	);
}
