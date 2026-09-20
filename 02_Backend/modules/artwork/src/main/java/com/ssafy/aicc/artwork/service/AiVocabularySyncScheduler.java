package com.ssafy.aicc.artwork.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "aicc.ai.vocabulary", name = "sync-enabled", havingValue = "true")
public class AiVocabularySyncScheduler {

	private static final Logger log = LoggerFactory.getLogger(AiVocabularySyncScheduler.class);

	private final AiVocabularySyncService syncService;

	public AiVocabularySyncScheduler(AiVocabularySyncService syncService) {
		this.syncService = syncService;
	}

	@Scheduled(
			fixedDelayString = "${aicc.ai.vocabulary.sync-delay:6h}",
			initialDelayString = "${aicc.ai.vocabulary.initial-delay:1m}"
	)
	public void synchronize() {
		try {
			AiVocabularySyncResult result = syncService.synchronize();
			log.info(
					"AI vocabulary synchronized. version={}, created={}, updated={}, deactivated={}, active={}",
					result.taxonomyVersion(), result.createdCount(), result.updatedCount(),
					result.deactivatedCount(), result.activeCount());
		} catch (RuntimeException exception) {
			log.warn("AI vocabulary synchronization failed. errorType={}",
					exception.getClass().getSimpleName());
		}
	}
}
