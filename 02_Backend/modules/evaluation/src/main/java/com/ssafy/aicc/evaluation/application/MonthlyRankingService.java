package com.ssafy.aicc.evaluation.application;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.MonthlyCreatorScorer.ScoredCreator;
import com.ssafy.aicc.evaluation.application.MonthlyRatingCalculator.RankedMonthlyArtwork;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;

/**
 * 월별 랭킹 조회(랭킹_기준.md §12~14).
 *
 * <p><b>저장된 레이팅을 읽지 않는다.</b> 그 달 경기를 다시 재생해서 순위를 낸다. 누적 레이팅은
 * 평생 기록이라 「이번 달에 잘한 사람」을 뽑을 수 없기 때문이다.
 *
 * <p>캐시를 두지 않았다. 980경기 재계산이 0.3ms라 요청마다 계산해도 된다. 대신 <b>커서 페이지마다
 * 다시 계산하지는 않는다</b> — 요청 한 번에 한 번만 재생하고 그 결과를 잘라 쓴다. 성능 문제가
 * 실측되면 월+스타일 단위 캐시를 얹는다.
 *
 * <p>체인에 봉인된 값과 같은 규칙이다. 정렬이나 임계값을 여기서 바꾸면 이미 봉인된 시즌의
 * `rankingHash`와 어긋난다.
 */
@Service
public class MonthlyRankingService {

	/** 집계 기준 시간대. 「달력 월」이 KST 기준이라는 뜻이다. */
	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	private static final long MILLI_PER_POINT = 1_000L;

	private final MonthlyMatchSource matchSource;
	private final ArtworkSummaryLookup summaryLookup;
	private final ArtworkCreatorLookup creatorLookup;
	private final StyleCatalog styleCatalog;
	private final MonthlyRatingCalculator calculator;
	private final MonthlyCreatorScorer scorer;

	public MonthlyRankingService(
			MonthlyMatchSource matchSource,
			ArtworkSummaryLookup summaryLookup,
			ArtworkCreatorLookup creatorLookup,
			StyleCatalog styleCatalog
	) {
		this.matchSource = matchSource;
		this.summaryLookup = summaryLookup;
		this.creatorLookup = creatorLookup;
		this.styleCatalog = styleCatalog;
		this.calculator = MonthlyRatingCalculator.v1();
		this.scorer = new MonthlyCreatorScorer(this.calculator.initialRatingMilli());
	}

	/**
	 * 월별 작품 랭킹 한 페이지.
	 *
	 * @param month {@code YYYY-MM}. null이면 이번 달(KST)
	 */
	@Transactional(readOnly = true)
	public MonthlyRankingPage<RankedMonthlyWork> works(
			long styleTagId, String month, String cursor, Integer limit) {

		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		YearMonth target = requireMonth(month);
		int pageSize = requireLimit(limit);
		Position after = RankingCursor.decode(cursor);

		Instant from = target.atDay(1).atStartOfDay(ZONE).toInstant();
		Instant to = target.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant();

		List<MonthlyMatch> matches = matchSource.findMatches(styleTagId, from, to);
		List<RankedMonthlyArtwork> all = calculator.rankOf(matches);
		Map<Long, Long> votes = MonthlyRatingCalculator.countVotes(matches);

		/* **숨겨진 작품은 순위를 매기기 전에 뺀다.**
		 *
		 * 전에는 페이지를 자른 뒤 작품 정보가 없는 줄을 건너뛰었다. 계산과 조회 사이에
		 * 숨겨지는 찰나를 가정한 처리였는데, 영구히 숨긴 작품에는 맞지 않았다 —
		 * 그 번호가 영영 비어서 시상대의 2위 칸이 빈 채로 남았고, `total` 도 숨긴 것까지
		 * 세고 있었다.
		 *
		 * **`votes` 에서 거르지 않는 것이 중요하다.** 경기 하나에 작품이 둘이라, 한쪽이
		 * 숨겨졌다고 그 경기를 빼면 상대의 Elo 까지 바뀐다 — 숨긴 작품과 싸워 이긴 기록이
		 * 없던 일이 된다. 숨긴 작품도 경기는 실제로 했다. 계산에는 넣고 보여줄 때만 뺀다.
		 *
		 * 조회는 한 번이다. `rankOf` 가 이미 그 달 전체를 메모리에 올려 두므로 요약도
		 * 한꺼번에 받는 편이 쪽마다 따로 묻는 것보다 낫다. */
		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(artworkIds(all));
		List<RankedMonthlyArtwork> ranked = all.stream()
				.filter(row -> summaries.containsKey(row.artworkId()))
				.toList();

		// 커서 위치를 목록에서 찾는다. 정렬 키가 (ratingMilli DESC, artworkId ASC) 두 값이라
		// 위치가 유일하게 정해진다. 재계산이 아니라 자르기이므로 페이지가 늘어도 비용이 같다.
		int start = after == null ? 0 : indexAfter(ranked, after);
		int end = Math.min(start + pageSize, ranked.size());
		List<RankedMonthlyArtwork> page = ranked.subList(start, end);
		boolean hasNext = end < ranked.size();
		List<RankedMonthlyWork> items = new ArrayList<>(page.size());
		for (int index = 0; index < page.size(); index++) {
			RankedMonthlyArtwork row = page.get(index);
			ArtworkSummary summary = summaries.get(row.artworkId());
			if (summary == null) {
				// 위에서 이미 걸렀으므로 여기까지 오지 않는다. 안전망으로만 둔다
				continue;
			}
			items.add(new RankedMonthlyWork(
					start + index + 1L,
					row.artworkId(),
					summary.title(),
					summary.thumbUrl(),
					summary.width(),
					summary.height(),
					Math.toIntExact(row.ratingMilli() / MILLI_PER_POINT),
					votes.getOrDefault(row.artworkId(), 0L),
					row.matchCount(),
					summary.creatorId(),
					summary.creatorNickname(),
					summary.creatorIsMentor()));
		}

		String nextCursor = null;
		if (hasNext) {
			RankedMonthlyArtwork last = page.get(page.size() - 1);
			nextCursor = RankingCursor.encode(last.ratingMilli(), last.artworkId());
		}
		// entered 는 그 달에 한 번이라도 나온 작품 수다. countVotes 가 승자·패자를 모두 담으므로
		// 그 크기가 곧 참여 수다. total(랭킹 대상)과 다른 수이며, 빈 화면 문구를 가르는 데 쓴다.
		return new MonthlyRankingPage<>(
				target.toString(), isOngoing(target), votes.size(),
				items, nextCursor, hasNext, ranked.size());
	}


	/**
	 * 월별 창작자 랭킹 한 페이지.
	 *
	 * <p>작품 순위를 먼저 내고 그것을 창작자로 묶는다. 점수 규칙은 {@link MonthlyCreatorScorer}에 있다.
	 *
	 * @param month {@code YYYY-MM}. null이면 이번 달(KST)
	 */
	@Transactional(readOnly = true)
	public MonthlyRankingPage<RankedMonthlyCreator> creators(
			long styleTagId, String month, String cursor, Integer limit) {

		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		YearMonth target = requireMonth(month);
		int pageSize = requireLimit(limit);
		Position after = RankingCursor.decode(cursor);

		List<MonthlyMatch> matches = matchSource.findMatches(
				styleTagId,
				target.atDay(1).atStartOfDay(ZONE).toInstant(),
				target.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant());

		List<RankedMonthlyArtwork> ranked = calculator.rankOf(matches);
		Map<Long, Long> votes = MonthlyRatingCalculator.countVotes(matches);
		List<ScoredCreator> scored = scorer.score(ranked, creatorLookup.findCreators(artworkIds(ranked)), votes);

		int start = after == null ? 0 : creatorIndexAfter(scored, after);
		int end = Math.min(start + pageSize, scored.size());
		List<ScoredCreator> page = scored.subList(start, end);
		boolean hasNext = end < scored.size();

		// 대표 작품 썸네일만 따로 읽는다. Presigned URL 이라 매번 새로 발급해야 한다.
		Set<Long> topIds = new LinkedHashSet<>();
		for (ScoredCreator row : page) {
			if (row.topDisplayableArtworkId() != null) {
				topIds.add(row.topDisplayableArtworkId());
			}
		}
		Map<Long, ArtworkSummary> tops = summaryLookup.findByIds(topIds);

		List<RankedMonthlyCreator> items = new ArrayList<>(page.size());
		for (int index = 0; index < page.size(); index++) {
			ScoredCreator row = page.get(index);
			ArtworkSummary top = row.topDisplayableArtworkId() == null
					? null : tops.get(row.topDisplayableArtworkId());
			items.add(new RankedMonthlyCreator(
					start + index + 1L,
					row.creatorId(),
					row.nickname(),
					row.isMentor(),
					row.profileImage(),
					Math.toIntExact(row.scoreMilli() / MILLI_PER_POINT),
					row.votes(),
					row.matches(),
					row.works(),
					top == null ? null : top.artworkId(),
					top == null ? null : top.thumbUrl()));
		}

		String nextCursor = null;
		if (hasNext) {
			ScoredCreator last = page.get(page.size() - 1);
			nextCursor = RankingCursor.encode(last.scoreMilli(), last.creatorId());
		}
		return new MonthlyRankingPage<>(
				target.toString(), isOngoing(target), votes.size(),
				items, nextCursor, hasNext, scored.size());
	}

	/** 창작자 목록에서 커서 다음 위치. 작품 쪽과 같은 규칙이고 키만 (점수, 창작자 id) 다. */
	private static int creatorIndexAfter(List<ScoredCreator> scored, Position after) {
		for (int index = 0; index < scored.size(); index++) {
			ScoredCreator row = scored.get(index);
			if (row.scoreMilli() == after.sortValue() && row.creatorId() == after.tieBreaker()) {
				return index + 1;
			}
			if (row.scoreMilli() < after.sortValue()
					|| (row.scoreMilli() == after.sortValue() && row.creatorId() > after.tieBreaker())) {
				return index;
			}
		}
		return scored.size();
	}

	/**
	 * 커서가 가리키는 항목 <b>다음</b> 위치. 못 찾으면 목록 끝이다.
	 *
	 * <p>커서 값이 정렬 키 그대로이므로 값 비교로 찾는다. 사이에 경기가 더 쌓여 위치가 밀려도
	 * 같은 기준으로 다시 찾으므로 건너뛰거나 겹치지 않는다.
	 */
	private static int indexAfter(List<RankedMonthlyArtwork> ranked, Position after) {
		for (int index = 0; index < ranked.size(); index++) {
			RankedMonthlyArtwork row = ranked.get(index);
			if (row.ratingMilli() == after.sortValue() && row.artworkId() == after.tieBreaker()) {
				return index + 1;
			}
			// 이미 지나쳤다면 그 자리가 다음이다 — 커서가 가리키던 항목이 사라진 경우다.
			if (row.ratingMilli() < after.sortValue()
					|| (row.ratingMilli() == after.sortValue() && row.artworkId() > after.tieBreaker())) {
				return index;
			}
		}
		return ranked.size();
	}

	/** 그 달이 아직 진행 중인가. 오늘이 속한 달이면 진행 중이다. */
	private static boolean isOngoing(YearMonth target) {
		return !target.isBefore(YearMonth.now(ZONE));
	}

	private static YearMonth requireMonth(String month) {
		if (month == null || month.isBlank()) {
			return YearMonth.now(ZONE);
		}
		try {
			return YearMonth.parse(month.trim());
		} catch (DateTimeParseException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "month 는 YYYY-MM 형식이어야 합니다.");
		}
	}

	private static int requireLimit(Integer limit) {
		if (limit == null) {
			return RankingQueryService.DEFAULT_LIMIT;
		}
		if (limit < 1 || limit > RankingQueryService.MAX_LIMIT) {
			throw new BusinessException(
					CommonErrorCode.INVALID_REQUEST,
					"limit 은 1 이상 " + RankingQueryService.MAX_LIMIT + " 이하여야 합니다.");
		}
		return limit;
	}

	private static Set<Long> artworkIds(List<RankedMonthlyArtwork> rows) {
		Set<Long> ids = new LinkedHashSet<>();
		for (RankedMonthlyArtwork row : rows) {
			ids.add(row.artworkId());
		}
		return ids;
	}
}
