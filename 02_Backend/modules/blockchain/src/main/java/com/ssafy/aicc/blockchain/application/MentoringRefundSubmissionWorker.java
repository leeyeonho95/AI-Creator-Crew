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
@ConditionalOnProperty(prefix = "aicc.blockchain", name = {"enabled", "mentoring-refund.enabled"},
		havingValue = "true")
public class MentoringRefundSubmissionWorker {
	private static final Logger log = LoggerFactory.getLogger(MentoringRefundSubmissionWorker.class);
	private final BlockchainRequestRepository requests;
	private final MentoringRefundSubmissionService submissions;
	private final int batchSize;

	public MentoringRefundSubmissionWorker(
			BlockchainRequestRepository requests,
			MentoringRefundSubmissionService submissions,
			@Value("${aicc.blockchain.mentoring-refund.submission-batch-size:10}") int batchSize
	) {
		if (batchSize <= 0) throw new IllegalArgumentException("mentoring refund batch size must be positive");
		this.requests = requests;
		this.submissions = submissions;
		this.batchSize = batchSize;
	}

	@Scheduled(fixedDelayString = "${aicc.blockchain.mentoring-refund.submission-delay:5s}",
			initialDelayString = "${aicc.blockchain.mentoring-refund.submission-delay:5s}")
	public void submitRequested() {
		for (String requestId : requests.findMentoringRefundSubmissionCandidates(PageRequest.of(0, batchSize))) {
			try {
				submissions.submit(requestId);
			} catch (BlockchainSubmissionStateException exception) {
				log.debug("Mentoring refund was claimed by another worker. requestId={}", requestId);
			} catch (RuntimeException exception) {
				log.error("Mentoring refund submission failed. requestId={}", requestId, exception);
			}
		}
	}
}
