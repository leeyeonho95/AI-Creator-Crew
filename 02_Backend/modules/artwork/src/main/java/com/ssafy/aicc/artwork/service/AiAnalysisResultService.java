package com.ssafy.aicc.artwork.service;

import java.time.OffsetDateTime;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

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
		succeed(claim, result, allowMock, true);
	}

	/**
	 * @param moderationRequired 심사기가 <b>없거나 실패했을 때</b> 사람이 볼 것인가.
	 *        {@code false} 면 「못 한 것은 판정을 안 한 것」으로 보고 통과시킨다
	 *        ({@code AiAnalysisProperties#moderationRequired}).
	 */
	@Transactional
	public void succeed(ClaimedAiAnalysisJob claim, AiAnalysisResult result, boolean allowMock,
			boolean moderationRequired) {
		AiAnalysisResponse response = result.response();
		AiAnalysisJob job = current(claim);
		if (job == null) return; // An expired lease may already belong to another worker.
		Artwork artwork = artworks.findByIdForUpdate(job.getArtworkId()).orElseThrow();
		if (artwork.getStatus() != ArtworkStatus.ANALYSIS_PENDING) return;
		ModerationDecision decision = ModerationDecision.valueOf(response.moderation().decision());
		AiComponentStatus tagging = AiComponentStatus.valueOf(response.tagging().status());
		AiComponentStatus moderation = AiComponentStatus.valueOf(response.moderation().status());
		/* 심사를 **못 한 것**과 심사가 **나쁜 것**은 다르다.
		 *
		 * 심사기가 실패하면 ML 은 `status=failed` 와 함께 `decision=review` 를 보낸다.
		 * 그 `review` 는 「의심스럽다」가 아니라 「판정할 수가 없었다」는 뜻이다.
		 * 그래서 아래 switch 로 흘려보내면 안 된다 — 심사기가 아예 없는 환경에서는
		 * **올라오는 작품이 전부 검수 대기에 쌓인다.**
		 *
		 * `moderationRequired` 가 그 둘 중 어느 쪽으로 읽을지를 정한다. 기본은 사람이
		 * 보는 쪽(true)이고, 심사기가 없는 환경만 끈다. */
		boolean unjudged = moderation == AiComponentStatus.failed;
		ArtworkStatus target = response.mock() && !allowMock ? ArtworkStatus.REVIEW_NEEDED
				: unjudged ? (moderationRequired ? ArtworkStatus.REVIEW_NEEDED : ArtworkStatus.ACTIVE)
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
			storeFreeTags(artwork, response.freeTags());
		}
		job.succeed(OffsetDateTime.now(), result.rawPayload(), response.schemaVersion(),
			"0.2", tagging, response.tagging().error(), moderation, decision,
			response.model().tagger(), response.model().moderator(), response.mock(), response.elapsedMs());
		artwork.applyModeration(target);
		events.publishEvent(new ArtworkAnalysisCompletedEvent(artwork.getId()));
	}

	/**
	 * VLM 이 낸 자유 태그를 해시태그로 붙인다.
	 *
	 * <p><b>전에는 받아서 버렸다.</b> {@code AiAnalysisResponse.freeTags} 를 읽어 형식까지
	 * 검사해 놓고(`RestAiAnalysisClient`) 아무 데도 저장하지 않았다. 사전에 없는 낱말이라
	 * {@code ai_analysis_job_tags} 에 넣을 수 없고({@code axis} 가 세 축뿐이다) 여기서 따로
	 * 다루지 않으면 갈 곳이 없다. 그래서 `hybrid` 엔진을 켜도 <b>VLM 이 낸 키워드가
	 * 화면에도 검색에도 안 나왔다.</b>
	 *
	 * <p>축 태그와 달리 <b>{@code target} 을 보지 않는다.</b> 축 태그는 검수 대기일 때
	 * {@code ai_analysis_job_tags} 에 담겼다가 승인 때 다시 붙지만, 자유 태그는 담길 곳이
	 * 없어 여기서 안 붙이면 영영 사라진다. 태그가 있다고 작품이 보이는 것은 아니다 —
	 * 공개 여부는 {@code artworks.status} 가 정한다.
	 *
	 * <p>확신도는 <b>비운다.</b> VLM 은 확신을 계산해서 내지 않는다. 0 을 넣으면 CLIP 의
	 * 숫자와 같은 칸에서 「확신 없음」으로 읽힌다.
	 */
	private void storeFreeTags(Artwork artwork, List<String> values) {
		if (values == null || values.isEmpty()) return;

		// 다시 분석하면 예전 AI 해시태그가 남아 쌓인다. 사람이 단 것은 건드리지 않는다.
		appliedTags.deleteAll(appliedTags.findAllByIdArtworkId(artwork.getId()).stream()
				.filter(link -> link.getTag().getCategory() == TagCategory.HASHTAG)
				.filter(link -> link.getSource() == TagSource.AI)
				.toList());
		appliedTags.flush();

		Set<String> used = appliedTags.findAllByIdArtworkId(artwork.getId()).stream()
				.map(link -> link.getTag().getCode())
				.collect(Collectors.toCollection(HashSet::new));

		for (String value : values) {
			String code = hashtagCode(value);
			// 형식에 안 맞는 것은 **조용히 건너뛴다.** 낱말 하나 때문에 분석 전체를
			// 실패로 만들 이유가 없다 — 축 태그와 달리 검색에만 쓰는 값이다.
			if (code == null || !used.add(code)) continue;
			Tag tag = tags.findByCategoryAndCode(TagCategory.HASHTAG, code)
					.orElseGet(() -> tags.save(Tag.create(TagCategory.HASHTAG, code, value.trim())));
			appliedTags.save(ArtworkTag.assign(artwork, tag, false, TagSource.AI, null));
		}
	}

	/**
	 * 자유 태그를 해시태그 코드로. {@code ArtworkUploadService.normalizeHashtag} 와 같은 규칙이다 —
	 * 사람이 「도시 거리」를 치고 AI 가 「도시거리」를 내면 같은 태그가 둘로 갈린다.
	 *
	 * <p>{@code ck_tags_code_format} 이 공백·{@code #}·{@code ,}·{@code .} 을 막고 소문자만 받는다.
	 * 사람 입력과 달리 <b>거절하지 않고 null 을 돌려준다.</b> 부르는 쪽이 건너뛴다.
	 */
	private static String hashtagCode(String value) {
		if (value == null) return null;
		String code = value.trim();
		if (code.startsWith("#")) code = code.substring(1);
		// 정규식이다. Java 15 부터 "\s" 는 **공백 한 칸** 이스케이프라 그대로 쓰면
		// 스페이스만 지우고 탭·줄바꿈을 놓친다. 컴파일은 통과해서 티가 안 난다.
		code = code.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
		return code.isBlank() || code.contains(",") || code.contains(".") ? null : code;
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
