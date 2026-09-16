package com.ssafy.aicc.evaluation.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.application.ArtworkRankingSource.PendingWorks;
import com.ssafy.aicc.evaluation.application.ArtworkRankingSource.RankedArtwork;
import com.ssafy.aicc.evaluation.application.RankingCursor.Position;
import com.ssafy.aicc.evaluation.error.EvaluationErrorCode;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.evaluation.rating.RatingTier;

/**
 * 스타일별 랭킹 조회(api.md 3.2~3.4). 별도 랭킹 테이블을 두지 않고 `artwork_ratings` 정렬로 계산한다
 * (설계 문서 3절의 결정). 캐시는 조회 성능 문제가 실측될 때 넣는다.
 */
@Service
public class RankingQueryService {

	/** api.md 3.2의 요청 규칙. 설정값이 아니라 명세에 박힌 값이므로 벗어나면 거절한다. */
	public static final int DEFAULT_LIMIT = 20;
	public static final int MAX_LIMIT = 50;

	private static final long MILLI_PER_POINT = 1_000L;

	private final ArtworkRankingSource rankingSource;
	private final CreatorRankingSource creatorRankingSource;
	private final ArtworkSummaryLookup summaryLookup;
	private final StyleCatalog styleCatalog;

	public RankingQueryService(
			ArtworkRankingSource rankingSource,
			CreatorRankingSource creatorRankingSource,
			ArtworkSummaryLookup summaryLookup,
			StyleCatalog styleCatalog
	) {
		this.rankingSource = rankingSource;
		this.creatorRankingSource = creatorRankingSource;
		this.summaryLookup = summaryLookup;
		this.styleCatalog = styleCatalog;
	}

	/**
	 * 작품 랭킹 한 페이지. `rank`는 cursor에 실어 두지 않고 매번 집계로 구한다. 페이지 사이에 Rating이
	 * 바뀌어도 표시된 순위가 실제 정렬과 어긋나지 않게 하려는 것이다.
	 */
	@Transactional(readOnly = true)
	public RankingPage<RankedWork> works(long styleTagId, String cursor, Integer limit) {
		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		int pageSize = requireLimit(limit);
		Position after = RankingCursor.decode(cursor);

		RankingCounts counts = rankingSource.count(styleTagId, after);
		// 한 건 더 읽어 다음 페이지 유무를 판단한다.
		List<RankedArtwork> rows = rankingSource.findPage(styleTagId, after, pageSize + 1);
		boolean hasNext = rows.size() > pageSize;
		List<RankedArtwork> page = hasNext ? rows.subList(0, pageSize) : rows;

		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(artworkIds(page));
		List<RankedWork> items = new ArrayList<>(page.size());
		for (int index = 0; index < page.size(); index++) {
			RankedArtwork row = page.get(index);
			ArtworkSummary summary = summaries.get(row.artworkId());
			if (summary == null) {
				// 집계와 목록 사이에 숨겨진 작품. 순위는 위치로 정하므로 빼면 그 번호가 비고, 남은 항목의
				// 순위는 흔들리지 않는다.
				continue;
			}
			items.add(toRankedWork(counts.beforeCursor() + index + 1, row, summary));
		}

		String nextCursor = null;
		if (hasNext) {
			RankedArtwork last = page.get(page.size() - 1);
			nextCursor = RankingCursor.encode(last.ratingMilli(), last.artworkId());
		}
		return new RankingPage<>(items, nextCursor, hasNext, counts.total());
	}

	/**
	 * 창작자 랭킹 한 페이지(api.md 3.3). 점수는 상위 3작 평균이며 3작 미만인 창작자는 목록에 없다.
	 *
	 * <p>점수 계산에는 숨긴 작품과 내려간 작품도 들어간다(성적 세탁 방지). 다만 대표 작품은 공개 작품에서만
	 * 고르므로, 최고 점수 작품이 숨겨져 있으면 `topWorkId`가 그 아래 공개 작품을 가리키거나 null이 된다.
	 */
	@Transactional(readOnly = true)
	public RankingPage<RankedCreator> creators(long styleTagId, String cursor, Integer limit) {
		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		int pageSize = requireLimit(limit);
		Position after = RankingCursor.decode(cursor);

		RankingCounts counts = creatorRankingSource.count(styleTagId, after);
		List<CreatorRankingSource.RankedCreator> rows =
				creatorRankingSource.findPage(styleTagId, after, pageSize + 1);
		boolean hasNext = rows.size() > pageSize;
		List<CreatorRankingSource.RankedCreator> page = hasNext ? rows.subList(0, pageSize) : rows;

		Map<Long, ArtworkSummary> summaries = summaryLookup.findByIds(topArtworkIds(page));
		List<RankedCreator> items = new ArrayList<>(page.size());
		for (int index = 0; index < page.size(); index++) {
			CreatorRankingSource.RankedCreator row = page.get(index);
			int score = Math.toIntExact(row.scoreMilli() / MILLI_PER_POINT);
			ArtworkSummary top = row.topPublicArtworkId() == null
					? null : summaries.get(row.topPublicArtworkId());
			items.add(new RankedCreator(
					counts.beforeCursor() + index + 1,
					row.creatorId(),
					row.nickname(),
					row.isMentor(),
					score,
					RatingTier.ofPoints(score).name(),
					row.countedWorks(),
					top == null ? null : top.artworkId(),
					top == null ? null : top.mediumUrl()));
		}

		String nextCursor = null;
		if (hasNext) {
			CreatorRankingSource.RankedCreator last = page.get(page.size() - 1);
			nextCursor = RankingCursor.encode(last.scoreMilli(), last.creatorId());
		}
		return new RankingPage<>(items, nextCursor, hasNext, counts.total());
	}

	/**
	 * 내 위치와 남은 경기 수(api.md 3.4). `rank`는 3.2와 같은 정렬 기준이며, 내 최고 작품을 cursor 위치로
	 * 넘겨 집계를 재사용한다 — `beforeCursor`가 자기 자신을 포함하므로 그 값이 곧 순위다.
	 *
	 * <p>`delta`는 직전 Snapshot entries와 비교해야 하는데 `ranking_snapshots`가 커밋 8이라 아직 없다.
	 * 그래서 현재는 항상 null이다. 명세 3.4도 "Snapshot이 없으면 null"이라 계약은 지켜진다.
	 */
	@Transactional(readOnly = true)
	public MyRanking me(long styleTagId, long userId) {
		if (!styleCatalog.isActiveStyle(styleTagId)) {
			throw new BusinessException(EvaluationErrorCode.STYLE_NOT_FOUND);
		}
		PendingWorks pending = rankingSource.countPending(styleTagId, userId);
		Optional<RankedArtwork> best = rankingSource.findBestOf(styleTagId, userId);
		if (best.isEmpty()) {
			return new MyRanking(null, pending);
		}

		RankedArtwork row = best.get();
		RankingCounts counts = rankingSource.count(styleTagId, new Position(row.ratingMilli(), row.artworkId()));
		Integer points = RatingDisclosure.publicPoints(row.ratingMilli(), row.matchCount());
		if (points == null) {
			throw new IllegalStateException("best artwork must be past the disclosure threshold: " + row.artworkId());
		}
		ArtworkSummary summary = summaryLookup.findByIds(Set.of(row.artworkId())).get(row.artworkId());
		return new MyRanking(
				new MyRanking.BestWork(
						row.artworkId(),
						summary == null ? null : summary.mediumUrl(),
						counts.beforeCursor(),
						counts.total(),
						points,
						null),
				pending);
	}

	private RankedWork toRankedWork(long rank, RankedArtwork row, ArtworkSummary summary) {
		Integer points = RatingDisclosure.publicPoints(row.ratingMilli(), row.matchCount());
		if (points == null) {
			// 자격 조건이 20회 이상이므로 여기에 오면 조회 조건이 깨진 것이다.
			throw new IllegalStateException("ranked artwork must be past the disclosure threshold: " + row.artworkId());
		}
		return new RankedWork(
				rank,
				row.artworkId(),
				summary.mediumUrl(),
				summary.width(),
				summary.height(),
				points,
				row.matchCount(),
				winRate(row.wins(), row.matchCount()),
				summary.creatorId(),
				summary.creatorNickname(),
				summary.creatorIsMentor(),
				RatingTier.ofPoints(points).name());
	}

	private int requireLimit(Integer limit) {
		if (limit == null) {
			return DEFAULT_LIMIT;
		}
		if (limit < 1 || limit > MAX_LIMIT) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST,
					"limit은 1부터 " + MAX_LIMIT + " 사이여야 합니다.");
		}
		return limit;
	}

	/** 대표 작품이 없는 창작자는 조회 대상에서 빠진다. 전부 숨김·내려간 경우다. */
	private static Set<Long> topArtworkIds(List<CreatorRankingSource.RankedCreator> rows) {
		Set<Long> ids = new LinkedHashSet<>(rows.size());
		for (CreatorRankingSource.RankedCreator row : rows) {
			if (row.topPublicArtworkId() != null) {
				ids.add(row.topPublicArtworkId());
			}
		}
		return ids;
	}

	private static Set<Long> artworkIds(List<RankedArtwork> rows) {
		Set<Long> ids = new LinkedHashSet<>(rows.size());
		for (RankedArtwork row : rows) {
			ids.add(row.artworkId());
		}
		return ids;
	}

	/** 표시용이라 소수점 넷째 자리 반올림이다. 봉인 대상이 아니다. */
	private static double winRate(long wins, long matchCount) {
		return Math.round((double) wins / matchCount * 10_000) / 10_000d;
	}
}
