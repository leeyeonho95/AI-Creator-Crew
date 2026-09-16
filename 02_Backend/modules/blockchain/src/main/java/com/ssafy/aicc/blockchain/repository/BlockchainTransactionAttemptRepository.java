package com.ssafy.aicc.blockchain.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.blockchain.domain.BlockchainTransactionAttempt;

public interface BlockchainTransactionAttemptRepository extends JpaRepository<BlockchainTransactionAttempt, Long> {

	Optional<BlockchainTransactionAttempt> findByBlockchainRequestIdAndAttemptNo(
			Long blockchainRequestId,
			int attemptNo
	);

	Optional<BlockchainTransactionAttempt> findByChainIdAndTxHash(long chainId, String txHash);

	Optional<BlockchainTransactionAttempt> findTopByBlockchainRequestIdOrderByAttemptNoDesc(
			Long blockchainRequestId
	);
}
