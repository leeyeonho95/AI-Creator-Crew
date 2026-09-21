package com.ssafy.aicc.blockchain.application;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.application.BlockchainSubmissionTransaction.WorkRegistrationPreparation;
import com.ssafy.aicc.blockchain.client.ChainListenerClient;
import com.ssafy.aicc.blockchain.client.ChainListenerException;
import com.ssafy.aicc.blockchain.client.ChainListenerFailure;
import com.ssafy.aicc.blockchain.client.ListenerSubmissionResponse;
import com.ssafy.aicc.blockchain.client.WorkRegistrationRequest;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;

@Service
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
public class WorkRegistrationSubmissionService {
	private static final String NOT_DEPLOYED = "NOT_DEPLOYED";

	private final ChainListenerClient listener;
	private final BlockchainSubmissionTransaction transaction;
	private final BlockchainProperties properties;

	public WorkRegistrationSubmissionService(
			ChainListenerClient listener,
			BlockchainSubmissionTransaction transaction,
			BlockchainProperties properties
	) {
		this.listener = listener;
		this.transaction = transaction;
		this.properties = properties;
	}

	public WorkRegistrationSubmission submit(String requestId) {
		WorkRegistrationPreparation preparation =
				transaction.prepareWorkRegistration(requestId, properties.chainId());
		try {
			ListenerSubmissionResponse response = listener.registerWork(new WorkRegistrationRequest(
					preparation.styleId(), preparation.contentHash(), preparation.metadataHash(),
					preparation.origin(), preparation.creatorAddress(), preparation.metadataUri()));
			transaction.markSubmitted(preparation, response.txHash(), now());
			return new WorkRegistrationSubmission(
					requestId, BlockchainRequestStatus.SUBMITTED, response.txHash(), null);
		} catch (ChainListenerException exception) {
			String errorCode = exception.externalCode() == null
					? exception.failure().name() : exception.externalCode();
			if (isPermanent(exception)) {
				transaction.markRejected(preparation, errorCode, now());
				return new WorkRegistrationSubmission(
						requestId, BlockchainRequestStatus.REJECTED, null, errorCode);
			}
			transaction.markUnknown(preparation, errorCode);
			return new WorkRegistrationSubmission(
					requestId, BlockchainRequestStatus.UNKNOWN, null, errorCode);
		}
	}

	private static boolean isPermanent(ChainListenerException exception) {
		return exception.failure() == ChainListenerFailure.REJECTED
				|| exception.failure() == ChainListenerFailure.CONFLICT
				|| NOT_DEPLOYED.equals(exception.externalCode());
	}

	private static OffsetDateTime now() {
		return OffsetDateTime.now(ZoneOffset.UTC);
	}
}
