package com.ssafy.aicc.blockchain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ssafy.aicc.artwork.service.ArtworkAnalysisCompletedEvent;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
public class WorkRegistrationAnalysisListener {
	private static final Logger log = LoggerFactory.getLogger(WorkRegistrationAnalysisListener.class);

	private final WorkRegistrationOrchestrationService orchestration;

	public WorkRegistrationAnalysisListener(WorkRegistrationOrchestrationService orchestration) {
		this.orchestration = orchestration;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onAnalysisCompleted(ArtworkAnalysisCompletedEvent event) {
		try {
			orchestration.requestIfEligible(event.artworkId()).ifPresent(result ->
					log.info("Work registration requested. artworkId={}, requestId={}, created={}",
							event.artworkId(), result.requestId(), result.created()));
		} catch (RuntimeException exception) {
			log.error("Work registration request creation failed after AI analysis. artworkId={}",
					event.artworkId(), exception);
		}
	}
}
