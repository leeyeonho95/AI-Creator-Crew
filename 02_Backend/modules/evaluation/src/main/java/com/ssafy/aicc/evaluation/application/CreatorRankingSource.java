package com.ssafy.aicc.evaluation.application;

import java.util.List;

import com.ssafy.aicc.evaluation.application.RankingCursor.Position;

/**
 * 창작자 랭킹 조회 포트(api.md 3.3). 점수는 해당 스타일에서 경기 20회 이상인 작품 중 상위 3작
 * Rating의 평균이고, 3작 미만인 창작자는 목록에 없다(RTG-05).
 *
 * <p>자격 조건이 작품 랭킹(3.2)과 <b>다르다</b>. 성적 세탁을 막기 위해 숨긴 작품과 내려간 작품도 점수에
 * 넣는다(체인 3-3). 표시용 대표 작품만 공개 작품으로 고른다.
 */
public interface CreatorRankingSource {

	/** 정렬은 `score_milli DESC, user_id ASC`다. */
	List<RankedCreator> findPage(long styleTagId, Position after, int limit);

	RankingCounts count(long styleTagId, Position after);

	/**
	 * @param scoreMilli     상위 3작 `rating_milli`의 평균. 0 방향 절단이다
	 * @param countedWorks   평균에 들어간 작품 수. 현재 규칙에서는 항상 3이다
	 * @param topPublicArtworkId 자격 작품 중 가장 높은 <b>공개</b> 작품. 전부 숨김·내려감이면 null이다
	 */
	record RankedCreator(
			long creatorId,
			String nickname,
			boolean isMentor,
			long scoreMilli,
			int countedWorks,
			Long topPublicArtworkId
	) {
	}
}
