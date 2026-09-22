package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.BlockchainSubmissionTransaction.SessionRewardPreparation;
import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ChainListenerException;
import com.ssafy.aicc.blockchain.client.ChainListenerFailure;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.SessionRewardRequest;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class SessionRewardSubmissionService {

	private final ChainListenerClient chainListenerClient;
	private final BlockchainSubmissionTransaction submissionTransaction;
	private final BlockchainProperties properties;

	public SessionRewardSubmissionService(
			ChainListenerClient chainListenerClient,
			BlockchainSubmissionTransaction submissionTransaction,
			BlockchainProperties properties
	) {
		this.chainListenerClient = chainListenerClient;
		this.submissionTransaction = submissionTransaction;
		this.properties = properties;
	}

	public SessionRewardSubmission submit(String requestId) {
		SessionRewardPreparation preparation = submissionTransaction
				.prepareSessionReward(requestId, properties.chainId());
		try {
			ListenerSubmissionResponse response = chainListenerClient.claimSessionReward(
					new SessionRewardRequest(
							preparation.walletAddress(),
							preparation.claimId(),
							preparation.completedPairs()));
			submissionTransaction.markSubmitted(preparation, response.txHash(), now());
			return new SessionRewardSubmission(
					requestId, BlockchainRequestStatus.SUBMITTED, response.txHash(), null);
		} catch (ChainListenerException exception) {
			String errorCode = exception.externalCode() != null
					? exception.externalCode()
					: exception.failure().name();
			if (isPermanentRejection(exception.failure())) {
				submissionTransaction.markRejected(preparation, errorCode, now());
				return new SessionRewardSubmission(
						requestId, BlockchainRequestStatus.REJECTED, null, errorCode);
			}

			submissionTransaction.markUnknown(preparation, errorCode);
			return new SessionRewardSubmission(
					requestId, BlockchainRequestStatus.UNKNOWN, null, errorCode);
		}
	}

	private static boolean isPermanentRejection(ChainListenerFailure failure) {
		return failure == ChainListenerFailure.REJECTED || failure == ChainListenerFailure.CONFLICT;
	}

	private static OffsetDateTime now() {
		return OffsetDateTime.now(ZoneOffset.UTC);
	}
}
