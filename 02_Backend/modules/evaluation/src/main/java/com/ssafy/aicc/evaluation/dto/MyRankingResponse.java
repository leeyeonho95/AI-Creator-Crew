package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.ArtworkRankingSource.PendingWorks;
import com.ssafy.aicc.evaluation.application.MyRanking;

/**
 * 내 랭킹 위치(api.md 3.4).
 *
 * @param best 이 스타일에 자격 작품(경기 20회 이상, 공개)이 없으면 null이다
 */
public record MyRankingResponse(BestWorkView best, PendingView pending) {

	public static MyRankingResponse from(MyRanking ranking) {
		return new MyRankingResponse(
				ranking.best() == null ? null : BestWorkView.from(ranking.best()),
				PendingView.from(ranking.pending()));
	}

	/**
	 * @param delta 직전 Snapshot 대비 변화량. Snapshot 기능(커밋 8)이 없어 현재는 항상 null이다
	 */
	public record BestWorkView(String workId, String thumbUrl, long rank, long total, int rating, Integer delta) {

		static BestWorkView from(MyRanking.BestWork best) {
			return new BestWorkView(
					String.valueOf(best.artworkId()),
					best.thumbUrl(),
					best.rank(),
					best.total(),
					best.rating(),
					best.delta());
		}
	}

	/**
	 * @param works         20회 미만인 내 공개 작품 수
	 * @param matchesNeeded 그 작품들이 랭킹에 오르기까지 필요한 경기 수의 합
	 */
	public record PendingView(int works, long matchesNeeded) {

		static PendingView from(PendingWorks pending) {
			return new PendingView(pending.works(), pending.matchesNeeded());
		}
	}
}
