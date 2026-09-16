package com.ssafy.aicc.evaluation.application;

import java.util.List;

import com.ssafy.aicc.evaluation.application.RankingCursor.Position;

/**
 * 작품 랭킹 조회 포트. `artwork_ratings`를 `artworks`·`artwork_tags`와 join해야 하므로 app이 구현한다.
 *
 * <p>자격 조건은 경기 20회 이상, `status = 'ACTIVE'`, `hidden = false`, 대표 스타일 일치다(RTG-04).
 * 정렬은 `rating_milli DESC, artwork_id ASC`이며 `idx_artwork_ratings_rating`이 그대로 받는다.
 */
public interface ArtworkRankingSource {

	/** 정렬에서 {@code after} 다음에 오는 자격 작품을 {@code limit}개까지. {@code after}가 null이면 처음부터. */
	List<RankedArtwork> findPage(long styleTagId, Position after, int limit);

	/**
	 * 자격 작품 총수와, 정렬에서 {@code after}까지의 개수. 두 값을 한 쿼리로 구한다.
	 * `rank`를 페이지마다 새로 계산하는 근거이며, cursor에 순위를 실어 두는 방식보다 정확하다.
	 */
	RankingCounts count(long styleTagId, Position after);

	record RankedArtwork(long artworkId, long ratingMilli, long wins, long losses, long matchCount) {
	}

	/** @param beforeCursor 이 페이지 첫 항목의 `rank`는 이 값 + 1이다 */
	record RankingCounts(long total, long beforeCursor) {
	}
}
