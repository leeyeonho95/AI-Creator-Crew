package com.ssafy.aicc.artwork.registration;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"remote.enabled", "work-registration.enabled"}, havingValue = "true")
class RemoteWorkRegistrationReconciliationWorker {
	private static final Logger log = LoggerFactory.getLogger(RemoteWorkRegistrationReconciliationWorker.class);

	private final RemoteWorkRegistrationCandidateRepository candidates;
	private final RemoteWorkRegistrationOrchestrationService orchestration;
	private final int batchSize;
	private long artworkCursor;

	RemoteWorkRegistrationReconciliationWorker(
			RemoteWorkRegistrationCandidateRepository candidates,
			RemoteWorkRegistrationOrchestrationService orchestration,
			@org.springframework.beans.factory.annotation.Value(
					"${aicc.blockchain.work-registration.reconciliation-batch-size:20}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("reconciliation batch size must be positive");
		this.candidates = candidates;
		this.orchestration = orchestration;
		this.batchSize = batchSize;
	}

	@Scheduled(
			fixedDelayString = "${aicc.blockchain.work-registration.reconciliation-delay:1m}",
			initialDelayString = "${aicc.blockchain.work-registration.reconciliation-delay:1m}")
	public void reconcile() {
		List<Long> artworkIds = candidates.findCandidateArtworkIds(artworkCursor, batchSize);
		if (artworkIds.isEmpty()) {
			artworkCursor = 0;
			return;
		}
		for (long artworkId : artworkIds) {
			artworkCursor = artworkId;
			try {
				orchestration.requestIfEligible(artworkId).ifPresent(result ->
						log.info("Missing remote work registration requested. artworkId={}, requestId={}",
								artworkId, result.requestId()));
			} catch (RuntimeException exception) {
				log.error("Remote work registration reconciliation failed. artworkId={}",
						artworkId, exception);
			}
		}
	}
}
