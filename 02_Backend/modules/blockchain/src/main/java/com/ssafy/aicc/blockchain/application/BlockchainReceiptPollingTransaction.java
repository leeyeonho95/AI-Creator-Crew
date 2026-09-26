package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class BlockchainReceiptPollingTransaction {

	private static final EnumSet<BlockchainRequestStatus> WAITING_STATUSES = EnumSet.of(
			BlockchainRequestStatus.SUBMITTED,
			BlockchainRequestStatus.CONFIRMING
	);

	private final BlockchainRequestRepository requestRepository;

	public BlockchainReceiptPollingTransaction(BlockchainRequestRepository requestRepository) {
		this.requestRepository = requestRepository;
	}

	@Transactional(readOnly = true)
	public List<String> findCandidates(OffsetDateTime now, int batchSize) {
		return requestRepository.findReceiptPollCandidates(
				WAITING_STATUSES, now, PageRequest.of(0, batchSize));
	}

	@Transactional
	public boolean reserve(String requestId, OffsetDateTime now, OffsetDateTime nextRetryAt) {
		return requestRepository.reserveReceiptPoll(
				requestId, WAITING_STATUSES, now, nextRetryAt) == 1;
	}
}
