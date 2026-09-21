package com.ssafy.aicc.artwork.service;

import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;

import com.ssafy.aicc.artwork.client.AiAnalysisResult;
import com.ssafy.aicc.artwork.client.AiAnalysisResponse;
import com.ssafy.aicc.artwork.domain.AiAnalysisJob;
import com.ssafy.aicc.artwork.domain.AiAnalysisJobTag;
import com.ssafy.aicc.artwork.domain.AiComponentStatus;
import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.ModerationDecision;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobRepository;
import com.ssafy.aicc.artwork.repository.AiAnalysisJobTagRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.repository.TagRepository;

@Service
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
public class AiAnalysisResultService {
	private final AiAnalysisJobRepository jobs;
	private final ArtworkRepository artworks;
	private final TagRepository tags;
	private final AiAnalysisJobTagRepository originalTags;
	private final ArtworkTagRepository appliedTags;
	private final ApplicationEventPublisher events;

	public AiAnalysisResultService(AiAnalysisJobRepository jobs, ArtworkRepository artworks,
			TagRepository tags, AiAnalysisJobTagRepository originalTags,
			ArtworkTagRepository appliedTags, ApplicationEventPublisher events) {
		this.jobs = jobs;
		this.artworks = artworks;
		this.tags = tags;
		this.originalTags = originalTags;
		this.appliedTags = appliedTags;
		this.events = events;
	}

	@Transactional
	public void succeed(ClaimedAiAnalysisJob claim, AiAnalysisResult result, boolean allowMock) {
		AiAnalysisResponse response = result.response();
		AiAnalysisJob job = current(claim);
		if (job == null) return; // An expired lease may already belong to another worker.
		Artwork artwork = artworks.findByIdForUpdate(job.getArtworkId()).orElseThrow();
		if (artwork.getStatus() != ArtworkStatus.ANALYSIS_PENDING) return;
		ModerationDecision decision = ModerationDecision.valueOf(response.moderation().decision());
		AiComponentStatus tagging = AiComponentStatus.valueOf(response.tagging().status());
		AiComponentStatus moderation = AiComponentStatus.valueOf(response.moderation().status());
		ArtworkStatus target = response.mock() && !allowMock ? ArtworkStatus.REVIEW_NEEDED
				: moderation == AiComponentStatus.failed ? ArtworkStatus.REVIEW_NEEDED
				: switch (decision) {
					case allow -> ArtworkStatus.ACTIVE;
					case review -> ArtworkStatus.REVIEW_NEEDED;
					case block -> ArtworkStatus.REJECTED;
				};
		Set<Long> seen = new HashSet<>();
		if (tagging == AiComponentStatus.ok) {
			if (target == ArtworkStatus.ACTIVE) {
				appliedTags.deleteAll(appliedTags.findAllByIdArtworkId(artwork.getId()).stream()
						.filter(link -> link.getTag().getCategory() != TagCategory.HASHTAG).toList());
				appliedTags.flush();
			}
			storeAxis(job, artwork, response.tags().style(), TagCategory.STYLE, target, seen);
			storeAxis(job, artwork, response.tags().subject(), TagCategory.SUBJECT, target, seen);
			storeAxis(job, artwork, response.tags().mood(), TagCategory.MOOD, target, seen);
		}
		job.succeed(OffsetDateTime.now(), result.rawPayload(), response.schemaVersion(),
			"0.2", tagging, response.tagging().error(), moderation, decision,
			response.model().tagger(), response.model().moderator(), response.mock(), response.elapsedMs());
		artwork.applyModeration(target);
		events.publishEvent(new ArtworkAnalysisCompletedEvent(artwork.getId()));
	}

	private void storeAxis(AiAnalysisJob job, Artwork artwork, List<AiAnalysisResponse.TagResult> values,
			TagCategory axis, ArtworkStatus target, Set<Long> seen) {
		if (axis == TagCategory.STYLE && values.size() != 1) {
			throw new IllegalArgumentException("AI response must contain one style");
		}
		for (AiAnalysisResponse.TagResult value : values) {
			Tag tag = tags.findByCategoryAndCode(axis, value.code())
					.filter(Tag::isActive)
					.orElseThrow(() -> new IllegalArgumentException("unknown AI tag: " + value.code()));
			if (!seen.add(tag.getId())) throw new IllegalArgumentException("duplicate AI tag");
			Long parent = null;
			if (value.parent() != null) {
				parent = tags.findByCategoryAndCode(axis, value.parent()).map(Tag::getId)
						.orElseThrow(() -> new IllegalArgumentException("unknown AI parent tag"));
				if (!parent.equals(tag.getParentId())) throw new IllegalArgumentException("invalid AI parent tag");
			} else if (tag.getParentId() != null) {
				throw new IllegalArgumentException("missing AI parent tag");
			}
			originalTags.save(AiAnalysisJobTag.record(job, tag, axis, parent, value.confidence()));
			if (target == ArtworkStatus.ACTIVE) {
				boolean primary = axis == TagCategory.STYLE;
				appliedTags.save(ArtworkTag.assign(artwork, tag, primary, TagSource.AI, value.confidence()));
			}
		}
	}

	@Transactional
	public void fail(ClaimedAiAnalysisJob claim, String code, boolean retry) {
		AiAnalysisJob job = current(claim);
		if (job == null) return;
		int attempt = job.getAttemptCount();
		Duration delay = switch (attempt) {
			case 1 -> Duration.ofSeconds(10);
			case 2 -> Duration.ofSeconds(30);
			case 3 -> Duration.ofMinutes(2);
			default -> Duration.ofMinutes(10);
		};
		job.fail(OffsetDateTime.now(), code, retry && attempt < 5, delay);
	}

	private AiAnalysisJob current(ClaimedAiAnalysisJob claim) {
		AiAnalysisJob job = jobs.findByIdForUpdate(claim.jobId()).orElseThrow();
		return job.ownsAttempt(claim.attempt()) ? job : null;
	}
}
