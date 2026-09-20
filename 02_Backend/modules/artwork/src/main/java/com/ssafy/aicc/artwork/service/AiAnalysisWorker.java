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
public class AiAnalysisWorker {
	private static final Logger log = LoggerFactory.getLogger(AiAnalysisWorker.class);
	private static final Duration LEASE = Duration.ofMinutes(2);

	private final AiAnalysisJobClaimService claims;
	private final AiAnalysisResultService results;
	private final ArtworkRepository artworks;
	private final ArtworkImageUrlResolver imageUrls;
	private final AiAnalysisClient client;
	private final AiAnalysisProperties properties;

	public AiAnalysisWorker(AiAnalysisJobClaimService claims, AiAnalysisResultService results,
			ArtworkRepository artworks, ArtworkImageUrlResolver imageUrls,
			AiAnalysisClient client, AiAnalysisProperties properties) {
		this.claims = claims;
		this.results = results;
		this.artworks = artworks;
		this.imageUrls = imageUrls;
		this.client = client;
		this.properties = properties;
	}

	@Scheduled(fixedDelayString = "${aicc.ai.worker.delay:5s}", initialDelayString = "${aicc.ai.worker.initial-delay:90s}")
	public void runOnce() {
		claims.claimNext(OffsetDateTime.now(), LEASE).ifPresent(this::process);
	}

	private void process(ClaimedAiAnalysisJob claim) {
		try {
			Artwork artwork = artworks.findById(claim.artworkId()).orElseThrow();
			URI imageUrl = URI.create(imageUrls.resolve(artwork.getImageObjectKey()));
			var response = client.analyze(imageUrl, String.valueOf(claim.artworkId()));
			results.succeed(claim, response, properties.allowMockResults());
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
