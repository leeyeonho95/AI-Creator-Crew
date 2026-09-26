package com.ssafy.aicc.artwork.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
// 분석 잡을 집는 worker 는 한 실행 파일에서만 돌린다. 3b 부터 artwork-service 가 돌리고 app 은 끈다(클라이언트는 남는다 — Studio 분류)
@ConditionalOnProperty(prefix = "aicc.ai.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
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
			// **메시지를 같이 남긴다.** 예전에는 클래스 이름만 찍었는데,
			// AiVocabularySyncException 의 값은 전부 메시지 안에 있다
			// ("historical tag code changed meaning: style-3" 같은 식이다).
			// 이름만 보고는 어느 규칙에 걸렸는지 알 수 없어, 2026-09-21 에
			// 태그 동기화가 조용히 실패한 걸 추적하는 데 배포를 한 번 더 써야 했다.
			// 담기는 것은 태그 코드와 축 이름뿐이라 감출 값이 없다.
			log.warn("AI vocabulary synchronization failed. errorType={}, message={}",
					exception.getClass().getSimpleName(), exception.getMessage());
		}
	}
}
