package com.ssafy.aicc.artwork.registration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ssafy.aicc.artwork.service.ArtworkAnalysisCompletedEvent;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"remote.enabled", "work-registration.enabled"}, havingValue = "true")
class RemoteWorkRegistrationAnalysisListener {
	private static final Logger log = LoggerFactory.getLogger(RemoteWorkRegistrationAnalysisListener.class);
	private final RemoteWorkRegistrationOrchestrationService orchestration;

	RemoteWorkRegistrationAnalysisListener(RemoteWorkRegistrationOrchestrationService orchestration) {
		this.orchestration = orchestration;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onAnalysisCompleted(ArtworkAnalysisCompletedEvent event) {
		try {
			orchestration.requestIfEligible(event.artworkId()).ifPresent(result ->
					log.info("Remote work registration requested. artworkId={}, requestId={}, created={}",
							event.artworkId(), result.requestId(), result.created()));
		} catch (RuntimeException exception) {
			// A reconciliation scan retries the same artwork using the deterministic request ID.
			log.error("Remote work registration failed after analysis. artworkId={}",
					event.artworkId(), exception);
		}
	}
}
