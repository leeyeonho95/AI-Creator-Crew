package com.ssafy.aicc.evaluation.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.evaluation.application.BlindPair.BlindArtwork;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.error.NotEnoughArtworksDetails;
import com.ssafy.aicc.evaluation.pairing.DrawContext;
import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.PairCandidate;
import com.ssafy.aicc.evaluation.pairing.PairCandidateSource;
import com.ssafy.aicc.evaluation.pairing.PairDrawer;
import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.IssuedPair;
import com.ssafy.aicc.evaluation.session.PlaySessionProperties;
import com.ssafy.aicc.evaluation.session.PlaySessionState;
import com.ssafy.aicc.evaluation.repository.VoteRepository;
import com.ssafy.aicc.evaluation.session.PairIdGenerator;
import com.ssafy.aicc.evaluation.session.PlaySessionStore;

/**
 * 투표 세션의 시작과 Pair 발급(api.md 2.3·2.4). DB에는 아무것도 쓰지 않는다. 첫 `pick`이 `play_sessions`
 * 행을 만들기 전까지 진행 중 상태는 Redis에만 있다.
 *
 * <p>Vote 저장과 Rating 갱신은 {@link VotePickService}가 맡는다. 이 클래스는 읽기와 Redis만 다룬다.
 */
@Service
public class PlayService {

	/** 날짜 경계. 체인 스펙 6-4와 같은 KST 자정이다. */
	private static final ZoneId REWARD_ZONE = ZoneId.of("Asia/Seoul");

	private final PlaySessionStore store;
	private final PlaySessionGuard guard;
	private final PairDrawer drawer;
	private final PairCandidateSource candidateSource;
	private final ArtworkSummaryLookup summaryLookup;
	private final StyleCatalog styleCatalog;
	private final VoteRepository voteRepository;
	private final PlaySessionProperties properties;
	private final Clock clock;

	public PlayService(
			PlaySessionStore store,
			PlaySessionGuard guard,
			PairDrawer drawer,
			PairCandidateSource candidateSource,
			ArtworkSummaryLookup summaryLookup,
			StyleCatalog styleCatalog,
			VoteRepository voteRepository,
			PlaySessionProperties properties,
			Clock clock
	) {
		this.store = store;
		this.guard = guard;
		this.drawer = drawer;
		this.candidateSource = candidateSource;
		this.summaryLookup = summaryLookup;
		this.styleCatalog = styleCatalog;
		this.voteRepository = voteRepository;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 스타일별로 지금 투표를 시작할 수 있는지(api.md 2.1). 후보 수는 모드를 모르는 상태에서 세므로
	 * `RECENT`나 `TOP`으로 실제 시작하면 {@code start}가 더 적은 수를 볼 수 있다.
	 */
	public List<StyleAvailability> availability(long userId) {
		Map<Long, Integer> counts = candidateSource.candidateCounts(userId);
		int minimum = properties.draw().minCandidates();
		List<StyleAvailability> availability = new ArrayList<>();
		for (StyleCatalog.Style style : styleCatalog.activeStyles()) {
			int workCount = counts.getOrDefault(style.tagId(), 0);
			boolean playable = workCount >= minimum;
			availability.add(new StyleAvailability(
					style.tagId(),
					style.displayName(),
					workCount,
					workCount / 2,
					playable,
					playable ? null : "작품 " + (minimum - workCount) + "장이 더 필요합니다"));
		}
		return availability;
	}

	/**
	 * 오늘 저장된 투표 수(api.md 2.2). 세션이 아니라 투표 시각으로 센다. 자정을 넘겨 이어 한 세션의
	 * 투표가 시작일로 몰리지 않게 하려는 것이며, 보상 상한의 기준도 투표 건이다.
	 */
	public TodayProgress today(long userId) {
		LocalDate today = LocalDate.ofInstant(clock.instant(), REWARD_ZONE);
		Instant from = today.atStartOfDay(REWARD_ZONE).toInstant();
		Instant to = today.plusDays(1).atStartOfDay(REWARD_ZONE).toInstant();
		return TodayProgress.of(voteRepository.countVotedBetween(userId, from, to));
	}

	/**
	 * Redis TTL 세션을 만든다. Pair는 뽑지 않는다. 시작 전에 후보 수를 확인해, 몇 쌍 진행한 뒤에야
	 * 후보가 없다는 것을 알게 되는 상황을 막는다.
	 *
	 * <p>후보 수는 모드 필터를 적용한 뒤 센다. `RECENT`로 30일 안의 작품이 8개가 안 되면 시작할 수 없다.
	 * 스타일 선택 화면({@code availability})은 모드를 모르므로 모드 없는 수를 쓴다. 둘이 다를 수 있다.
	 */
	public PlaySessionState start(long userId, long styleTagId, PlayMode mode, Integer targetPairs) {
		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		Instant now = clock.instant();
		PlaySessionState state = PlaySessionState.start(userId, styleTagId, mode, targetPairs, now);
		int eligible = eligibleCount(state, now);
		int minimum = properties.draw().minCandidates();
		int required = targetPairs == null ? minimum : Math.max(minimum, targetPairs * 2);
		if (eligible < required) {
			throw new BusinessException(
					EvaluationErrorCode.NOT_ENOUGH_ARTWORKS,
					NotEnoughArtworksDetails.of(styleTagId, eligible, required));
		}
		store.create(state);
		return state;
	}

	/**
	 * 미소비 Pair를 먼저 돌려주고 부족한 만큼만 새로 발급한다. 새로고침 복원(VOT-11)이 이것이다.
	 * 같은 요청을 다시 보내면 같은 `pairId`가 나온다.
	 *
	 * <p>후보가 소진됐거나 목표 수에 도달했으면 빈 목록이다. 프론트는 빈 목록을 받으면 `finish`를 부른다.
	 */
	public List<BlindPair> next(String sessionId, long userId, int count) {
		PlaySessionState state = guard.requireActive(sessionId, userId);
		int wanted = Math.max(1, Math.min(count, properties.maxPrefetch()));

		List<BlindPair> views = new ArrayList<>(collect(sessionId, state, wanted));
		if (views.size() < wanted) {
			// 보여 줄 수 없어 버린 Pair가 있으면 그만큼 다시 뽑는다. 버린 Pair는 큐에서 사라졌고
			// 그 작품은 shown에 남아 다시 뽑히지 않는다. 한 번만 재시도한다 — 두 번째에도 모자라면
			// 후보가 실제로 없는 것이고, 빈 목록은 프론트에 "finish 하라"는 뜻이다.
			PlaySessionState refreshed = store.find(sessionId).orElse(state);
			views.addAll(collect(sessionId, refreshed, wanted - views.size()));
		}
		return views;
	}

	/** 큐에 남은 것을 먼저 쓰고 부족한 만큼 발급한 뒤, 보여 줄 수 있는 것만 돌려준다. */
	private List<BlindPair> collect(String sessionId, PlaySessionState state, int wanted) {
		List<IssuedPair> pairs = new ArrayList<>(store.peek(sessionId, wanted));
		int missing = wanted - pairs.size();
		if (missing > 0) {
			List<PairCandidate> candidates = candidateSource.candidates(state.styleTagId());
			DrawContext context = new DrawContext(
					sessionId, state.userId(), state.mode(), store.shownArtworkIds(sessionId),
					state.issuedPairs(), clock.instant());
			List<DrawnPair> drawn = drawer.draw(candidates, context, missing);
			if (!drawn.isEmpty()) {
				pairs.addAll(store.issue(sessionId, drawn).issued());
			}
		}
		return blind(sessionId, pairs);
	}

	/**
	 * 로그인 전 체험(api.md 2.7). 세션도 Vote도 만들지 않고 Redis에도 쓰지 않는다. 후보가 가장 많은
	 * 스타일에서 `RECOMMENDED` 규칙으로 뽑는다. `pairId`는 `demo-` 접두어라 제출하면 400이다.
	 */
	public List<BlindPair> demo(int count) {
		Map<Long, Integer> counts = candidateSource.candidateCounts(0L);
		Optional<Long> richest = counts.entrySet().stream()
				.filter(entry -> entry.getValue() >= properties.draw().minCandidates())
				.max(Map.Entry.<Long, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
				.map(Map.Entry::getKey);
		if (richest.isEmpty()) {
			return List.of();
		}
		int wanted = Math.max(1, Math.min(count, properties.maxPrefetch()));
		Instant now = clock.instant();
		// voterId 0은 어떤 창작자와도 일치하지 않는다. 비로그인이라 제외할 본인 작품이 없다.
		DrawContext context = new DrawContext(
				UUID.randomUUID().toString(), 0L, PlayMode.RECOMMENDED, Set.of(), 0, now);
		List<IssuedPair> pairs = new ArrayList<>(wanted);
		for (DrawnPair drawn : drawer.draw(candidateSource.candidates(richest.get()), context, wanted)) {
			pairs.add(IssuedPair.of(PairIdGenerator.nextDemo(), drawn, now));
		}
		return blind(null, pairs);
	}

	private int eligibleCount(PlaySessionState state, Instant now) {
		DrawContext context = new DrawContext(
				state.sessionId(), state.userId(), state.mode(), Set.of(), 0, now);
		return drawer.eligible(candidateSource.candidates(state.styleTagId()), context).size();
	}

	/**
	 * Presigned URL은 짧게 살므로 응답을 만들 때마다 새로 조회한다.
	 *
	 * <p>발급 뒤에 작품이 숨겨지거나 내려가면 요약이 없다. 그 Pair는 보여 줄 수 없으므로 큐에서 버린다.
	 * 빼기만 하면 큐 앞에 계속 남아 세션이 막힌다. 특히 {@code count=1}이면 영구히 빈 응답이 된다.
	 *
	 * @param sessionId Redis에 저장된 세션. 체험({@code demo})은 저장된 Pair가 없으므로 null이다
	 */
	private List<BlindPair> blind(String sessionId, List<IssuedPair> pairs) {
		Set<Long> artworkIds = new HashSet<>();
		for (IssuedPair pair : pairs) {
			artworkIds.add(pair.leftArtworkId());
			artworkIds.add(pair.rightArtworkId());
		}
		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(artworkIds);

		List<BlindPair> views = new ArrayList<>(pairs.size());
		for (IssuedPair pair : pairs) {
			ArtworkSummary left = summaries.get(pair.leftArtworkId());
			ArtworkSummary right = summaries.get(pair.rightArtworkId());
			if (left == null || right == null) {
				store.discard(sessionId, pair.pairId());
				continue;
			}
			views.add(new BlindPair(pair.pairId(), BlindArtwork.from(left), BlindArtwork.from(right)));
		}
		return views;
	}
}
