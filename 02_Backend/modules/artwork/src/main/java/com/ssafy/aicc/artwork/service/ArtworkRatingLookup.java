package com.ssafy.aicc.artwork.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 작품의 Rating을 읽는 포트. artwork 모듈은 `artwork_ratings`(평가 모듈 소유)를 직접 알지 못하므로
 * app이 구현한다. {@link ArtworkImageUrlResolver}와 같은 방향의 경계다.
 *
 * <p>공개 규칙은 평가 쪽 기준(RTG-02, RTG-04)을 그대로 따른다. 경기 10회 미만이면 점수·승률·순위가
 * 전부 null이고, 20회 미만이면 순위만 null이다. artwork 모듈이 이 규칙을 다시 판단하지 않는다.
 */
public interface ArtworkRatingLookup {

	/** 작품 상세에 채울 Rating 요약. `artwork_ratings` 행이 없으면 비어 있다(경기 0회와 같다). */
	Optional<RatingSummary> findSummary(long artworkId);

	/**
	 * 경기를 한 번이라도 치렀는지. 대표 스타일 변경을 첫 경기 후 금지하는 판정(결정 D19)에 쓴다.
	 * 스타일이 바뀌면 그 스타일에 쌓인 Rating의 근거가 흔들리기 때문이다.
	 */
	boolean hasAnyMatch(long artworkId);

	/**
	 * Rating 내림차순 작품 ID 한 페이지. 갤러리의 `sort=rating`이 쓴다.
	 *
	 * <p><b>경기 20회 이상만 담는다.</b> 10회 미만은 점수를 공개하지 않는데 순서에 넣으면 위치만으로
	 * 상대적 Rating이 드러나 RTG-02를 우회한다. 10~19회는 점수가 이미 공개되므로 RTG-02와 무관하고,
	 * `/api/rankings/works`와 같은 집합을 보여 두 화면의 순위가 갈리지 않게 하려는 것이다(RTG-04).
	 *
	 * @param cursor 이전 응답의 `nextCursor`. 형식은 구현이 정하고 호출자는 그대로 주고받는다
	 */
	RatedPage findRankEligible(Long styleTagId, List<String> hashtagCodes, String cursor, int limit);

	/**
	 * 번호별 Rating·경기 수. 내 작품 목록이 자기 표로 만든 목록에 붙인다. 경기를 한 번도 치르지 않은 작품은 결과에 없다
	 * (경기 0회 — 측정 중).
	 *
	 * @param rankIds 화풍 안 순위까지 알아야 하는 번호(화면에 나갈 한 페이지)
	 */
	Map<Long, Standing> findStandings(Collection<Long> artworkIds, Collection<Long> rankIds);

	/**
	 * @param rating    경기 10회 미만이면 null
	 * @param winRate   경기 10회 미만이면 null. 소수점 넷째 자리까지
	 * @param styleRank 대표 스타일 안에서의 순위. 경기 20회 미만이면 null
	 */
	record RatingSummary(Integer rating, long matchCount, Double winRate, Integer styleRank) {
	}

	/**
	 * @param rating       경기 10회 미만이면 null
	 * @param styleRank    순위를 묻지 않았거나 순위 자격 전이면 null
	 * @param rankEligible 「순위권」 필터에 들어가는 경기 수인가
	 * @param measuring    아직 점수를 공개하지 않는 경기 수인가(「측정 중」 필터)
	 */
	record Standing(Integer rating, long matchCount, Integer styleRank, boolean rankEligible, boolean measuring) {

		/** 경기를 한 번도 치르지 않은 작품 */
		public static final Standing NONE = new Standing(null, 0, null, false, true);
	}

	/** @param artworkIds Rating 내림차순. 호출자가 이 순서를 유지해야 한다 */
	record RatedPage(List<Long> artworkIds, String nextCursor, boolean hasNext, long total) {

		public RatedPage {
			artworkIds = artworkIds == null ? List.of() : List.copyOf(artworkIds);
		}
	}
}
