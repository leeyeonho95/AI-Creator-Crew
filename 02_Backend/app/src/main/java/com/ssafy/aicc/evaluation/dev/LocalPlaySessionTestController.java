package com.ssafy.aicc.evaluation.dev;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.evaluation.application.ArtworkSummary;
import com.ssafy.aicc.evaluation.application.ArtworkSummaryLookup;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.pairing.DrawContext;
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;
import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;
import com.ssafy.aicc.evaluation.pairing.PairDrawer;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionProperties;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.session.PlaySessionStatus;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.CompleteResult;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.ConsumeResult;
import com.ssafy.aicc.evaluation.session.PlaySessionStore.IssueResult;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * local 프로필 전용 Play Session 검증 도구. 실제 `RedisPlaySessionStore`, `PairDrawer`, 그리고 PostgreSQL의 공개 작품을
 * 읽는 `PairCandidateSource`·`ArtworkSummaryLookup`을 쓴다. 개발 도구이므로 Pair 응답에 Rating·창작자를 그대로 노출한다
 * (업무 API의 블라인드 규칙과 다르다).
 */
@Profile("local")
@Tag(name = "Local Play Session Test", description = "local 프로필 전용 투표 세션·Pair 저장소 검증 API")
@RestController
class LocalPlaySessionTestController {

	private final PlaySessionStore store;
	private final PairDrawer drawer;
	private final PairCandidateSource candidateSource;
	private final ArtworkSummaryLookup summaryLookup;
	private final PlaySessionProperties properties;
	private final StringRedisTemplate redis;
	private final Clock clock;

	LocalPlaySessionTestController(
			PlaySessionStore store,
			PairDrawer drawer,
			PairCandidateSource candidateSource,
			ArtworkSummaryLookup summaryLookup,
			PlaySessionProperties properties,
			StringRedisTemplate redis,
			Clock clock
	) {
		this.store = store;
		this.drawer = drawer;
		this.candidateSource = candidateSource;
		this.summaryLookup = summaryLookup;
		this.properties = properties;
		this.redis = redis;
		this.clock = clock;
	}

	@Operation(summary = "Play Session 로컬 검증 페이지", hidden = true)
	@GetMapping(value = "/dev/play-test", produces = MediaType.TEXT_HTML_VALUE)
	ResponseEntity<Resource> page() {
		return ResponseEntity.ok()
				.contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
				.cacheControl(CacheControl.noStore())
				.body(new ClassPathResource("play-test/index.html"));
	}

	@Operation(summary = "스타일의 실제 후보 작품 (ACTIVE, 비숨김, 대표 스타일 일치)")
	@GetMapping("/dev/play/candidates")
	ApiResponse<List<CandidateView>> candidates(@RequestParam long styleTagId) {
		List<PairCandidate> candidates = candidateSource.candidates(styleTagId);
		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(ids(candidates));
		List<CandidateView> views = new ArrayList<>(candidates.size());
		for (PairCandidate candidate : candidates) {
			views.add(CandidateView.of(candidate, summaries.get(candidate.artworkId())));
		}
		return ApiResponse.of(views);
	}

	@Operation(summary = "세션 생성")
	@PostMapping("/dev/play/sessions")
	@ResponseStatus(HttpStatus.CREATED)
	ApiResponse<SessionView> start(@Valid @RequestBody StartRequest request) {
		if (request.targetPairs() != null && request.targetPairs() <= 0) {
			throw new IllegalArgumentException("targetPairs must be positive when present");
		}
		PlaySessionState probe = PlaySessionState.start(
				request.userId(), request.styleTagId(), request.mode(), request.targetPairs(), clock.instant());
		int eligible = drawer.eligible(candidateSource.candidates(request.styleTagId()),
				new DrawContext(probe.sessionId(), request.userId(), request.mode(), Set.of(), 0, clock.instant())).size();
		if (eligible < properties.draw().minCandidates()) {
			throw new BusinessException(EvaluationErrorCode.NOT_ENOUGH_ARTWORKS);
		}
		store.create(probe);
		return ApiResponse.of(view(probe));
	}

	@Operation(summary = "세션 상태")
	@GetMapping("/dev/play/sessions/{sessionId}")
	ApiResponse<SessionView> session(@PathVariable String sessionId) {
		return ApiResponse.of(view(requireSession(sessionId)));
	}

	@Operation(summary = "미소비 Pair 재사용 + 부족분 발급")
	@GetMapping("/dev/play/sessions/{sessionId}/next")
	ApiResponse<NextResponse> next(@PathVariable String sessionId, @RequestParam(defaultValue = "3") int count) {
		int wanted = Math.max(1, Math.min(count, properties.maxPrefetch()));
		PlaySessionState state = requireSession(sessionId);
		if (state.status() == PlaySessionStatus.COMPLETED) {
			throw new BusinessException(EvaluationErrorCode.VOTE_SESSION_COMPLETED);
		}

		List<PairCandidate> candidates = candidateSource.candidates(state.styleTagId());
		List<IssuedPair> reused = store.peek(sessionId, wanted);
		List<IssuedPair> issued = List.of();
		String issueStatus = "NOT_NEEDED";
		int missing = wanted - reused.size();
		if (missing > 0) {
			DrawContext context = new DrawContext(
					sessionId, state.userId(), state.mode(), store.shownArtworkIds(sessionId),
					state.issuedPairs(), clock.instant());
			List<DrawnPair> drawn = drawer.draw(candidates, context, missing);
			IssueResult result = store.issue(sessionId, drawn);
			issued = result.issued();
			issueStatus = result.status().name();
		}

		Map<Long, PairCandidate> byId = index(candidates);
		Set<Long> artworkIds = new HashSet<>();
		for (IssuedPair pair : reused) {
			artworkIds.add(pair.leftArtworkId());
			artworkIds.add(pair.rightArtworkId());
		}
		for (IssuedPair pair : issued) {
			artworkIds.add(pair.leftArtworkId());
			artworkIds.add(pair.rightArtworkId());
		}
		// Presigned URL은 짧게 살므로 응답을 만들 때마다 새로 조회한다.
		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(artworkIds);

		List<PairView> pairs = new ArrayList<>();
		for (IssuedPair pair : reused) {
			pairs.add(PairView.of(pair, true, byId, summaries));
		}
		for (IssuedPair pair : issued) {
			pairs.add(PairView.of(pair, false, byId, summaries));
		}
		return ApiResponse.of(new NextResponse(pairs, reused.size(), issued.size(), issueStatus));
	}

	@Operation(summary = "Pair 소비")
	@PostMapping("/dev/play/sessions/{sessionId}/consume")
	ApiResponse<ConsumeResponse> consume(@PathVariable String sessionId, @Valid @RequestBody ConsumeRequest request) {
		ConsumeResult result = store.consume(sessionId, request.pairId());
		int donePairs = store.find(sessionId).map(PlaySessionState::donePairs).orElse(0);
		return ApiResponse.of(new ConsumeResponse(result, donePairs));
	}

	@Operation(summary = "세션 완료")
	@PostMapping("/dev/play/sessions/{sessionId}/complete")
	ApiResponse<CompleteResponse> complete(@PathVariable String sessionId) {
		CompleteResult result = store.complete(sessionId);
		PlaySessionStatus status = store.find(sessionId).map(PlaySessionState::status).orElse(null);
		return ApiResponse.of(new CompleteResponse(result, status));
	}

	@Operation(summary = "세션의 Redis 키 덤프")
	@GetMapping("/dev/play/sessions/{sessionId}/keys")
	ApiResponse<List<KeyView>> keys(@PathVariable String sessionId) {
		List<KeyView> views = new ArrayList<>();
		String sessionKey = "aicc:play:session:" + sessionId;
		views.add(keyView(sessionKey));
		views.add(keyView(sessionKey + ":queue"));
		views.add(keyView(sessionKey + ":shown"));
		List<String> queued = redis.opsForList().range(sessionKey + ":queue", 0, -1);
		if (queued != null) {
			for (String pairId : queued) {
				views.add(keyView("aicc:play:pair:" + pairId));
			}
		}
		return ApiResponse.of(views);
	}

	@Operation(summary = "추첨 분포 확인 (Redis 미사용, 실제 후보 사용)")
	@PostMapping("/dev/play/distribution")
	ApiResponse<DistributionResponse> distribution(@Valid @RequestBody DistributionRequest request) {
		PairDrawer sampler = new PairDrawer(drawer.policy(), new Random(request.seed()));
		List<PairCandidate> candidates = candidateSource.candidates(request.styleTagId());
		Map<GapBand, Integer> bands = new EnumMap<>(GapBand.class);
		Map<Integer, Integer> goldPositions = new HashMap<>();
		int total = 0;
		int gold = 0;
		for (int session = 0; session < request.sessions(); session++) {
			DrawContext context = new DrawContext(
					UUID.randomUUID().toString(), 0L, PlayMode.RECOMMENDED, Set.of(), 0, clock.instant());
			for (DrawnPair pair : sampler.draw(candidates, context, request.pairsPerSession())) {
				bands.merge(pair.band(), 1, Integer::sum);
				total++;
				if (pair.goldStandard()) {
					gold++;
					goldPositions.merge(pair.position() % 10, 1, Integer::sum);
				}
			}
		}
		return ApiResponse.of(new DistributionResponse(candidates.size(), total, bands, gold, goldPositions));
	}

	private PlaySessionState requireSession(String sessionId) {
		return store.find(sessionId)
				.orElseThrow(() -> new BusinessException(EvaluationErrorCode.VOTE_SESSION_EXPIRED));
	}

	private SessionView view(PlaySessionState state) {
		String sessionKey = "aicc:play:session:" + state.sessionId();
		Long queueLength = redis.opsForList().size(sessionKey + ":queue");
		Long shownCount = redis.opsForSet().size(sessionKey + ":shown");
		Long ttl = redis.getExpire(sessionKey, TimeUnit.SECONDS);
		return new SessionView(
				state.sessionId(), state.userId(), state.styleTagId(), state.mode(), state.targetPairs(),
				state.donePairs(), state.issuedPairs(), state.status(), state.startedAt().toString(),
				queueLength == null ? 0 : queueLength, shownCount == null ? 0 : shownCount, ttl == null ? -2 : ttl);
	}

	private static Set<Long> ids(List<PairCandidate> candidates) {
		Set<Long> ids = new HashSet<>(candidates.size());
		for (PairCandidate candidate : candidates) {
			ids.add(candidate.artworkId());
		}
		return ids;
	}

	private static Map<Long, PairCandidate> index(List<PairCandidate> candidates) {
		Map<Long, PairCandidate> byId = new HashMap<>();
		for (PairCandidate candidate : candidates) {
			byId.put(candidate.artworkId(), candidate);
		}
		return byId;
	}

	private KeyView keyView(String key) {
		DataType type = redis.type(key);
		long size = switch (type == null ? DataType.NONE : type) {
			case HASH -> orZero(redis.opsForHash().size(key));
			case LIST -> orZero(redis.opsForList().size(key));
			case SET -> orZero(redis.opsForSet().size(key));
			default -> 0L;
		};
		Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
		return new KeyView(key, type == null ? "none" : type.code(), Boolean.TRUE.equals(redis.hasKey(key)),
				ttl == null ? -2 : ttl, size);
	}

	private static long orZero(Long value) {
		return value == null ? 0L : value;
	}

	record StartRequest(
			@Min(1) long userId,
			@Min(1) long styleTagId,
			@NotNull PlayMode mode,
			Integer targetPairs
	) {
	}

	record SessionView(
			String sessionId,
			long userId,
			long styleTagId,
			PlayMode mode,
			Integer targetPairs,
			int donePairs,
			int issuedPairs,
			PlaySessionStatus status,
			String startedAt,
			long queueLength,
			long shownCount,
			long ttlSeconds
	) {
	}

	record CandidateView(
			String workId,
			long creatorId,
			String creatorNickname,
			long ratingPoints,
			long matchCount,
			String createdAt,
			String mediumUrl
	) {

		static CandidateView of(PairCandidate candidate, ArtworkSummary summary) {
			return new CandidateView(
					Long.toString(candidate.artworkId()),
					candidate.creatorId(),
					summary == null ? null : summary.creatorNickname(),
					candidate.ratingMilli() / 1_000L,
					candidate.matchCount(),
					candidate.createdAt().toString(),
					summary == null ? null : summary.mediumUrl());
		}
	}

	record PairSideView(
			String workId,
			long creatorId,
			String creatorNickname,
			long ratingPoints,
			long matchCount,
			String mediumUrl,
			Integer width,
			Integer height
	) {

		static PairSideView of(long artworkId, Map<Long, PairCandidate> byId, Map<Long, ArtworkSummary> summaries) {
			PairCandidate candidate = byId.get(artworkId);
			ArtworkSummary summary = summaries.get(artworkId);
			return new PairSideView(
					Long.toString(artworkId),
					candidate == null ? 0 : candidate.creatorId(),
					summary == null ? null : summary.creatorNickname(),
					candidate == null ? 0 : candidate.ratingMilli() / 1_000L,
					candidate == null ? 0 : candidate.matchCount(),
					summary == null ? null : summary.mediumUrl(),
					summary == null ? null : summary.width(),
					summary == null ? null : summary.height());
		}
	}

	record PairView(
			String pairId,
			int position,
			GapBand band,
			boolean goldStandard,
			long gapPoints,
			boolean reused,
			PairSideView a,
			PairSideView b
	) {

		static PairView of(IssuedPair pair, boolean reused, Map<Long, PairCandidate> byId, Map<Long, ArtworkSummary> summaries) {
			PairSideView a = PairSideView.of(pair.leftArtworkId(), byId, summaries);
			PairSideView b = PairSideView.of(pair.rightArtworkId(), byId, summaries);
			return new PairView(pair.pairId(), pair.position(), pair.band(), pair.goldStandard(),
					Math.abs(a.ratingPoints() - b.ratingPoints()), reused, a, b);
		}
	}

	record NextResponse(List<PairView> pairs, int reusedCount, int issuedCount, String issueStatus) {
	}

	record ConsumeRequest(@NotBlank String pairId) {
	}

	record ConsumeResponse(ConsumeResult result, int donePairs) {
	}

	record CompleteResponse(CompleteResult result, PlaySessionStatus status) {
	}

	record KeyView(String key, String type, boolean exists, long ttlSeconds, long size) {
	}

	record DistributionRequest(
			@Min(1) long styleTagId,
			@Min(1) @Max(500) int sessions,
			@Min(1) @Max(20) int pairsPerSession,
			long seed
	) {
	}

	record DistributionResponse(
			int candidateCount,
			int totalPairs,
			Map<GapBand, Integer> bands,
			int goldPairs,
			Map<Integer, Integer> goldPositionsInBlock
	) {
	}
}
