package com.ssafy.aicc.blockchain.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"enabled", "mentoring-release.enabled"},
		havingValue = "true")
public class MentoringReleaseSubmissionWorker {
	private static final Logger log = LoggerFactory.getLogger(MentoringReleaseSubmissionWorker.class);

	private final BlockchainRequestRepository requests;
	private final MentoringReleaseSubmissionService submissions;
	private final int batchSize;

	public MentoringReleaseSubmissionWorker(
			BlockchainRequestRepository requests,
			MentoringReleaseSubmissionService submissions,
			@Value("${aicc.blockchain.mentoring-release.submission-batch-size:10}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("mentoring release batch size must be positive");
		this.requests = requests;
		this.submissions = submissions;
		this.batchSize = batchSize;
	}

	@Scheduled(fixedDelayString = "${aicc.blockchain.mentoring-release.submission-delay:5s}",
			initialDelayString = "${aicc.blockchain.mentoring-release.submission-delay:5s}")
	public void submitRequested() {
		for (String requestId : requests.findMentoringReleaseSubmissionCandidates(PageRequest.of(0, batchSize))) {
			try {
				submissions.submit(requestId);
			} catch (BlockchainSubmissionStateException exception) {
				log.debug("Mentoring release was claimed by another worker. requestId={}", requestId);
			} catch (RuntimeException exception) {
				log.error("Mentoring release submission failed. requestId={}", requestId, exception);
			}
		}
	}
}
