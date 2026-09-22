package com.ssafy.aicc.report.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.service.ArtworkImageUrlResolver;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.report.dto.WorkReportResponse;

/**
 * 작품 성적 리포트(SC-14 · 문서 §6.7).
 *
 * <p><b>왜 서버가 계산하나.</b> 화면도 같은 식을 들고 있지만({@code shared/lib/wilson.ts}),
 * 상대의 해시태그와 그때의 레이팅은 화면이 알 수 없다. 경기 목록을 통째로 내려보내면
 * 100경기짜리 작품에 상대 100장의 태그까지 실려 나간다.
 *
 * <p><b>20경기를 못 채우면 분석을 안 준다.</b> 표본이 모자란 판정을 숫자로 보여주면 그걸
 * 믿고 그림을 고친다 — 손해다. 레이팅 자체도 10경기 전에는 안 준다({@code RatingDisclosure}).
 * 추이는 그 전에도 준다. 「오르고 있다」는 표본과 무관하게 사실이다.
 */
@Service
public class WorkReportService {

	/** 표본이 적다고 알릴 경계. 20~49경기는 참고용이다 */
	private static final long LOW_SAMPLE_UNTIL = 50;

	/** 접전으로 볼 레이팅 차 */
	private static final long CLOSE_WITHIN = 50;
	/** 구간을 가르는 레이팅 차 */
	private static final long BAND_GAP = 200;

	/** 천적으로 부르려면 이만큼은 붙어봐야 한다. 두 판 지고 천적이라 할 수 없다 */
	private static final int NEMESIS_MIN_MET = 3;

	/** 목록으로 내려보내는 표본 수. 더 주면 화면이 못 그리고 응답만 무거워진다 */
	private static final int SAMPLE = 6;
	private static final int NEMESIS_MAX = 5;
	private static final int PATTERN_MAX = 5;

	private static final long MILLI_PER_POINT = 1_000L;

	private final WorkReportQuery query;
	private final ArtworkImageUrlResolver imageUrlResolver;

	public WorkReportService(WorkReportQuery query, ArtworkImageUrlResolver imageUrlResolver) {
		this.query = query;
		this.imageUrlResolver = imageUrlResolver;
	}

	@Transactional(readOnly = true)
	public WorkReportResponse of(long ownerId, long artworkId) {
		/* 남의 작품은 **없는 것처럼** 답한다. 403 이면 그 번호가 있다는 사실이 샌다 */
		WorkReportQuery.Head head = query.head(artworkId, ownerId)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "작품을 찾을 수 없습니다."));

		List<WorkReportQuery.Match> matches = query.matches(artworkId);
		boolean analyzed = RatingDisclosure.rankEligible(head.matchCount());

		return new WorkReportResponse(
				String.valueOf(head.artworkId()),
				imageUrlResolver.resolve(head.objectKey()),
				String.valueOf(head.styleTagId()),
				RatingDisclosure.publicPoints(head.ratingMilli(), head.matchCount()),
				head.matchCount(),
				analyzed,
				Math.max(0, RatingDisclosure.RANK_ELIGIBLE_FROM - head.matchCount()),
				analyzed && head.matchCount() < LOW_SAMPLE_UNTIL,
				head.wins(),
				head.losses(),
				trend(matches),
				analyzed ? closeLosses(matches) : new WorkReportResponse.CloseLosses(0, List.of()),
				analyzed ? patterns(matches, true) : List.of(),
				analyzed ? patterns(matches, false) : List.of(),
				analyzed ? sample(matches, true) : List.of(),
				analyzed ? sample(matches, false) : List.of(),
				analyzed ? nemeses(matches) : List.of(),
				analyzed ? bands(matches) : new WorkReportResponse.Bands(0, 0, 0),
				analyzed ? head2head(matches) : List.of());
	}

	/**
	 * 추이.
	 *
	 * <p><b>경기 수가 적어도 준다.</b> 분석은 20경기부터지만 선 하나는 표본과 상관없이 사실이다 —
	 * 방금 올린 작품이 어떻게 되고 있는지가 가장 궁금한 때다. 화면은 두 점 미만이면 스스로
	 * 「쌓이지 않았습니다」를 그린다.
	 */
	private static List<WorkReportResponse.TrendPoint> trend(List<WorkReportQuery.Match> matches) {
		return matches.stream()
				.map(match -> new WorkReportResponse.TrendPoint(
						match.at(), Math.toIntExact(match.myRatingAfter() / MILLI_PER_POINT)))
				.toList();
	}

	/** 레이팅 차 {@value #CLOSE_WITHIN} 이내로 진 경기. 「조금만 달랐으면」이 몇 번이었나 */
	private WorkReportResponse.CloseLosses closeLosses(List<WorkReportQuery.Match> matches) {
		List<WorkReportQuery.Match> close = matches.stream()
				.filter(match -> !match.won())
				.filter(match -> Math.abs(match.myRatingBefore() - match.oppRatingBefore())
						<= CLOSE_WITHIN * MILLI_PER_POINT)
				.toList();

		return new WorkReportResponse.CloseLosses(
				close.size(),
				close.stream().limit(SAMPLE).map(this::opponent).toList());
	}

	/**
	 * 해시태그별 강약.
	 *
	 * <p>판정은 <b>패율의 신뢰구간</b>이 전체 패율을 넘느냐다. 리프트는 크기를 말할 때만 쓴다 —
	 * 표본이 셋인 태그에서 리프트 2.0 은 아무 뜻이 없다({@link Wilson}).
	 *
	 * @param weak true 면 약점(확실히 더 진다), false 면 강점(확실히 덜 진다)
	 */
	private List<WorkReportResponse.Pattern> patterns(
			List<WorkReportQuery.Match> matches, boolean weak) {
		Map<Long, Set<String>> tagsOf = query.hashtagsOf(
						matches.stream().map(WorkReportQuery.Match::oppArtworkId).distinct().toList())
				.stream()
				.collect(Collectors.groupingBy(WorkReportQuery.Hashtag::artworkId,
						Collectors.mapping(WorkReportQuery.Hashtag::name, Collectors.toSet())));

		long total = matches.size();
		long totalLosses = matches.stream().filter(match -> !match.won()).count();
		if (total == 0 || totalLosses == 0) {
			// 한 판도 안 졌으면 약점이 없고, 강점도 「덜 진다」로는 말할 수 없다
			return List.of();
		}
		double baseline = (double) totalLosses / total;

		Map<String, long[]> counts = new LinkedHashMap<>();
		for (WorkReportQuery.Match match : matches) {
			for (String tag : tagsOf.getOrDefault(match.oppArtworkId(), Set.of())) {
				long[] winLoss = counts.computeIfAbsent(tag, key -> new long[2]);
				if (match.won()) {
					winLoss[0]++;
				} else {
					winLoss[1]++;
				}
			}
		}

		List<WorkReportResponse.Pattern> found = new ArrayList<>();
		for (Map.Entry<String, long[]> entry : counts.entrySet()) {
			long wins = entry.getValue()[0];
			long losses = entry.getValue()[1];
			long met = wins + losses;
			Wilson.Interval interval = Wilson.of(losses, met);

			boolean hit = weak ? interval.lower() > baseline : interval.upper() < baseline;
			if (!hit) {
				continue;
			}
			/* 리프트는 「진 상대 중 이 태그 비율 ÷ 전체 상대 중 이 태그 비율」이다.
			   판정에는 안 쓰고 화면이 크기를 말하는 데만 쓴다 */
			double lift = ((double) losses / totalLosses) / ((double) met / total);
			found.add(new WorkReportResponse.Pattern(entry.getKey(), round(lift), wins, losses));
		}

		Comparator<WorkReportResponse.Pattern> order = weak
				? Comparator.comparingDouble(WorkReportResponse.Pattern::lift).reversed()
				: Comparator.comparingDouble(WorkReportResponse.Pattern::lift);
		return found.stream().sorted(order).limit(PATTERN_MAX).toList();
	}

    /** 이긴 상대 · 진 상대 표본. <b>계산이 없어 거짓말할 여지가 없다</b> — 그림 보는 사람에게는 빠르다 */
	private List<WorkReportResponse.Opponent> sample(
			List<WorkReportQuery.Match> matches, boolean won) {
		return matches.stream()
				.filter(match -> match.won() == won)
				.map(this::opponent)
				// 같은 상대를 여러 번 만났으면 한 번만 싣는다. 표본이 여섯인데 넷이 같으면 소용없다
				.collect(Collectors.toMap(
						WorkReportResponse.Opponent::workId, o -> o, (first, second) -> first,
						LinkedHashMap::new))
				.values().stream()
				.limit(SAMPLE)
				.toList();
	}

	/** {@value #NEMESIS_MIN_MET} 번 이상 붙어서 더 많이 진 상대 */
	private List<WorkReportResponse.Nemesis> nemeses(List<WorkReportQuery.Match> matches) {
		return tally(matches).values().stream()
				.filter(row -> row.won + row.lost >= NEMESIS_MIN_MET)
				.filter(row -> row.lost > row.won)
				.sorted(Comparator.comparingLong((Tally row) -> row.lost).reversed())
				.limit(NEMESIS_MAX)
				.map(row -> new WorkReportResponse.Nemesis(
						String.valueOf(row.match.oppArtworkId()),
						thumbUrl(row.match),
						row.match.oppHandle(),
						row.match.oppNickname(),
						row.won + row.lost,
						row.lost))
				.toList();
	}

	/**
	 * 패배를 상대 레이팅 구간으로 나눈다.
	 *
	 * <p>{@code below} 가 많으면 <b>인상이 일관되지 않다</b>는 신호다 — 나보다 훨씬 낮은 상대에게
	 * 지는 것은 실력이 아니라 그날그날 다르게 읽힌다는 뜻이다.
	 */
	private static WorkReportResponse.Bands bands(List<WorkReportQuery.Match> matches) {
		long gap = BAND_GAP * MILLI_PER_POINT;
		long below = 0;
		long near = 0;
		long above = 0;
		for (WorkReportQuery.Match match : matches) {
			if (match.won()) {
				continue;
			}
			long difference = match.oppRatingBefore() - match.myRatingBefore();
			if (difference <= -gap) {
				below++;
			} else if (difference >= gap) {
				above++;
			} else {
				near++;
			}
		}
		return new WorkReportResponse.Bands(below, near, above);
	}

	/** 붙어본 작품별 전적. 많이 붙은 순 */
	private List<WorkReportResponse.HeadToHead> head2head(List<WorkReportQuery.Match> matches) {
		return tally(matches).values().stream()
				.sorted(Comparator.comparingLong((Tally row) -> row.won + row.lost).reversed())
				.map(row -> new WorkReportResponse.HeadToHead(
						String.valueOf(row.match.oppArtworkId()),
						thumbUrl(row.match),
						row.match.oppHandle(),
						row.match.oppNickname(),
						row.won,
						row.lost))
				.toList();
	}

	private static Map<Long, Tally> tally(List<WorkReportQuery.Match> matches) {
		Map<Long, Tally> byOpponent = new LinkedHashMap<>();
		for (WorkReportQuery.Match match : matches) {
			Tally row = byOpponent.computeIfAbsent(match.oppArtworkId(), key -> new Tally(match));
			if (match.won()) {
				row.won++;
			} else {
				row.lost++;
			}
		}
		return byOpponent;
	}

	private WorkReportResponse.Opponent opponent(WorkReportQuery.Match match) {
		return new WorkReportResponse.Opponent(
				String.valueOf(match.oppArtworkId()),
				thumbUrl(match),
				match.oppHandle(),
				match.oppNickname());
	}

	/** 숨긴 작품은 주소를 안 준다. 숨긴 사람의 뜻이 남의 리포트에서 뚫리면 안 된다 */
	private String thumbUrl(WorkReportQuery.Match match) {
		if (match.oppHidden() || match.oppObjectKey() == null) {
			return null;
		}
		return imageUrlResolver.resolve(match.oppObjectKey());
	}

	/** 화면이 소수 둘까지만 쓴다. 더 주면 정밀해 보여서 나쁘다 */
	private static double round(double value) {
		return Math.round(value * 100) / 100.0;
	}

	private static final class Tally {
		private final WorkReportQuery.Match match;
		private long won;
		private long lost;

		private Tally(WorkReportQuery.Match match) {
			this.match = match;
		}
	}
}
