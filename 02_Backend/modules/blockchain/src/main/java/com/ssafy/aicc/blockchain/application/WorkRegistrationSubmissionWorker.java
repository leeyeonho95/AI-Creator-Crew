package com.ssafy.aicc.blockchain.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

@Component
@ConditionalOnProperty(
		prefix = "aicc.blockchain", name = {"enabled", "work-registration.enabled"}, havingValue = "true")
public class WorkRegistrationSubmissionWorker {
	private static final Logger log = LoggerFactory.getLogger(WorkRegistrationSubmissionWorker.class);

	private final BlockchainRequestRepository requests;
	private final WorkRegistrationSubmissionService submissions;
	private final BlockchainProperties properties;

	public WorkRegistrationSubmissionWorker(
			BlockchainRequestRepository requests,
			WorkRegistrationSubmissionService submissions,
			BlockchainProperties properties
	) {
		this.requests = requests;
		this.submissions = submissions;
		this.properties = properties;
	}

	@Scheduled(
			fixedDelayString = "${aicc.blockchain.work-registration.submission-delay:5s}",
			initialDelayString = "${aicc.blockchain.work-registration.submission-delay:5s}")
	public void submitRequested() {
		for (String requestId : requests.findWorkRegistrationSubmissionCandidates(
				PageRequest.of(0, properties.workRegistration().submissionBatchSize()))) {
			try {
				submissions.submit(requestId);
			} catch (BlockchainSubmissionStateException exception) {
				log.debug("Work registration request was claimed by another worker. requestId={}", requestId);
			} catch (RuntimeException exception) {
				log.error("Work registration submission failed unexpectedly. requestId={}", requestId, exception);
			}
		}
	}
}
