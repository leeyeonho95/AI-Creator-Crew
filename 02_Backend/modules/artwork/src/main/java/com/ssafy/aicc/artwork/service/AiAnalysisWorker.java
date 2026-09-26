package com.ssafy.aicc.artwork.service;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.artwork.client.AiAnalysisClient;
import com.ssafy.aicc.artwork.client.AiAnalysisClientException;
import com.ssafy.aicc.artwork.client.AiAnalysisFailure;
import com.ssafy.aicc.artwork.config.AiAnalysisProperties;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;

@Component
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
// 분석 잡을 집는 worker 는 한 실행 파일에서만 돌린다. 3b 부터 artwork-service 가 돌리고 app 은 끈다(클라이언트는 남는다 — Studio 분류)
@ConditionalOnProperty(prefix = "aicc.ai.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AiAnalysisWorker {
	private static final Logger log = LoggerFactory.getLogger(AiAnalysisWorker.class);
	private static final Duration LEASE = Duration.ofMinutes(2);

	private final AiAnalysisJobClaimService claims;
	private final AiAnalysisResultService results;
	private final ArtworkRepository artworks;
	private final ArtworkImageUrlResolver imageUrls;
	private final AiAnalysisClient client;
	private final AiAnalysisProperties properties;
	private final AiAnalysisResultCache cache;

	public AiAnalysisWorker(AiAnalysisJobClaimService claims, AiAnalysisResultService results,
			ArtworkRepository artworks, ArtworkImageUrlResolver imageUrls,
			AiAnalysisClient client, AiAnalysisProperties properties, AiAnalysisResultCache cache) {
		this.claims = claims;
		this.results = results;
		this.artworks = artworks;
		this.imageUrls = imageUrls;
		this.client = client;
		this.properties = properties;
		this.cache = cache;
	}

	@Scheduled(fixedDelayString = "${aicc.ai.worker.delay:5s}", initialDelayString = "${aicc.ai.worker.initial-delay:90s}")
	public void runOnce() {
		claims.claimNext(OffsetDateTime.now(), LEASE).ifPresent(this::process);
	}

	private void process(ClaimedAiAnalysisJob claim) {
		try {
			Artwork artwork = artworks.findById(claim.artworkId()).orElseThrow();
			// 확인 화면이 출품 전에 같은 그림을 이미 분석했으면 그 결과를 쓴다. ml 이 장당 0.8 초라
			// 두 번 돌릴 여유가 없다. 없으면 원래대로 분석한다 — 캐시는 정답의 근거가 아니다.
			var cached = cache.find(artwork.getImageSha256Hash());
			if (cached.isPresent()) {
				log.debug("AI 분석 캐시 적중: jobId={}, artworkId={}", claim.jobId(), claim.artworkId());
				results.succeed(claim, cached.get(), properties.allowMockResults(),
						properties.moderationRequired());
				return;
			}
			URI imageUrl = URI.create(imageUrls.resolve(artwork.getImageObjectKey()));
			var result = client.analyze(imageUrl, String.valueOf(claim.artworkId()));
			cache.put(artwork.getImageSha256Hash(), result);
			results.succeed(claim, result, properties.allowMockResults(),
						properties.moderationRequired());
		} catch (AiAnalysisClientException exception) {
			boolean retry = exception.failure() == AiAnalysisFailure.TIMEOUT
					|| exception.failure() == AiAnalysisFailure.UNAVAILABLE
					|| exception.failure() == AiAnalysisFailure.IMAGE_FETCH;
			results.fail(claim, exception.failure().name(), retry);
			log.warn("AI analysis request failed: jobId={}, failure={}", claim.jobId(), exception.failure());
		} catch (RuntimeException exception) {
			results.fail(claim, "RESULT_APPLY_FAILED", false);
			log.error("AI analysis result could not be applied: jobId={}", claim.jobId(), exception);
		}
	}
}
