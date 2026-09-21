package com.ssafy.aicc.blockchain;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.BlockchainReceiptService;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
public class WorkRegistrationReconciliationWorker {
	private static final Logger log = LoggerFactory.getLogger(WorkRegistrationReconciliationWorker.class);

	private final WorkRegistrationReconciliationRepository candidates;
	private final WorkRegistrationOrchestrationService orchestration;
	private final BlockchainReceiptService receipts;
	private final BlockchainProperties properties;
	private long artworkCursor;
	private long requestCursor;

	public WorkRegistrationReconciliationWorker(
			WorkRegistrationReconciliationRepository candidates,
			WorkRegistrationOrchestrationService orchestration,
			BlockchainReceiptService receipts,
			BlockchainProperties properties
	) {
		this.candidates = candidates;
		this.orchestration = orchestration;
		this.receipts = receipts;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.blockchain.work-registration.reconciliation-delay:1m}",
			initialDelayString = "${aicc.blockchain.work-registration.reconciliation-delay:1m}")
	public void reconcile() {
		int batchSize = properties.workRegistration().reconciliationBatchSize();
		reconcileMissingRequests(batchSize);
		reconcileMissingProjections(batchSize);
	}

	private void reconcileMissingRequests(int batchSize) {
		List<Long> artworkIds = candidates.findMissingRequestArtworkIds(artworkCursor, batchSize);
		if (artworkIds.isEmpty()) {
			artworkCursor = 0;
			return;
		}
		for (long artworkId : artworkIds) {
			artworkCursor = artworkId;
			try {
				orchestration.requestIfEligible(artworkId).ifPresent(result ->
						log.info("Missing work registration request reconciled. artworkId={}, requestId={}",
								artworkId, result.requestId()));
			} catch (RuntimeException exception) {
				log.error("Work registration request reconciliation failed. artworkId={}", artworkId, exception);
			}
		}
	}

	private void reconcileMissingProjections(int batchSize) {
		List<WorkRegistrationReconciliationRepository.ConfirmedProjectionCandidate> requests =
				candidates.findMissingConfirmedProjections(requestCursor, batchSize);
		if (requests.isEmpty()) {
			requestCursor = 0;
			return;
		}
		for (var request : requests) {
			requestCursor = request.requestDbId();
			try {
				receipts.reconcileConfirmedWorkRegistration(request.requestId());
				log.info("Missing work registration projection reconciled. requestId={}", request.requestId());
			} catch (RuntimeException exception) {
				log.error("Work registration projection reconciliation failed. requestId={}",
						request.requestId(), exception);
			}
		}
	}
}
