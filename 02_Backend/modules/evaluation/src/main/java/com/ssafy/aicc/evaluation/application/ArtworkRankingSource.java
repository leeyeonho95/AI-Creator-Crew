package com.ssafy.aicc.evaluation.application;

import java.util.List;
import java.util.Optional;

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

	/**
	 * 이 스타일에서 해당 창작자의 최고 자격 작품. 자격 조건은 {@link #findPage}와 같아야 한다 —
	 * 다르면 `rank`를 매길 수 없는 작품이 `best`로 나온다(api.md 3.4).
	 */
	Optional<RankedArtwork> findBestOf(long styleTagId, long creatorId);

	/** 아직 20회를 못 채워 랭킹에 오르지 못한 그 창작자의 공개 작품 집계. */
	PendingWorks countPending(long styleTagId, long creatorId);

	record RankedArtwork(long artworkId, long ratingMilli, long wins, long losses, long matchCount) {
	}

	/**
	 * @param works          20회 미만인 공개 작품 수
	 * @param matchesNeeded  각 작품의 `20 - matchCount` 합. 경기가 없는 작품은 20으로 센다
	 */
	record PendingWorks(int works, long matchesNeeded) {

		static PendingWorks none() {
			return new PendingWorks(0, 0L);
		}
	}
}
