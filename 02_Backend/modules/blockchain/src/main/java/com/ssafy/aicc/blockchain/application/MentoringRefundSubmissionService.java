package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ChainListenerException;
import com.ssafy.aicc.blockchain.client.ChainListenerFailure;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.MentoringRefundRequest;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"enabled", "mentoring-refund.enabled"},
		havingValue = "true")
public class MentoringRefundSubmissionService {
	private final ChainListenerClient listener;
	private final BlockchainSubmissionTransaction transaction;
	private final BlockchainProperties properties;

	public MentoringRefundSubmissionService(
			ChainListenerClient listener, BlockchainSubmissionTransaction transaction,
			BlockchainProperties properties
	) {
		this.listener = listener;
		this.transaction = transaction;
		this.properties = properties;
	}

	public BlockchainRequestStatus submit(String requestId) {
		BlockchainSubmissionTransaction.MentoringRefundPreparation preparation =
				transaction.prepareMentoringRefund(requestId, properties.chainId());
		try {
			ListenerSubmissionResponse response = listener.refundMentoring(
					new MentoringRefundRequest(preparation.escrowRequestId()));
			transaction.markSubmitted(preparation, response.txHash(), now());
			return BlockchainRequestStatus.SUBMITTED;
		} catch (ChainListenerException exception) {
			String errorCode = exception.externalCode() == null
					? exception.failure().name() : exception.externalCode();
			if (exception.failure() == ChainListenerFailure.REJECTED
					|| exception.failure() == ChainListenerFailure.CONFLICT
					|| "NOT_DEPLOYED".equals(exception.externalCode())) {
				transaction.markRejected(preparation, errorCode, now());
				return BlockchainRequestStatus.REJECTED;
			}
			transaction.markUnknown(preparation, errorCode);
			return BlockchainRequestStatus.UNKNOWN;
		}
	}

	private static OffsetDateTime now() {
		return OffsetDateTime.now(ZoneOffset.UTC);
	}
}
