package com.ssafy.aicc.evaluation.application;

/**
 * 내 랭킹 위치(api.md 3.4, RTG-08).
 *
 * @param best    자격 작품이 없으면 null이다
 * @param pending 아직 20회를 못 채운 내 공개 작품 집계
 */
public record MyRanking(BestWork best, ArtworkRankingSource.PendingWorks pending) {

	/**
	 * @param rank  3.2와 같은 정렬에서의 위치
	 * @param total 자격 작품 수
	 * @param delta 직전 Snapshot 대비 변화량. Snapshot 기능(커밋 8) 전까지는 항상 null이다
	 */
	public record BestWork(long artworkId, String thumbUrl, long rank, long total, int rating, Integer delta) {
	}
}
