package com.ssafy.aicc.common.composition;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 작품 성적 리포트 조각(결정 #37, {@code docs/features/msa-composition-api.md} §6).
 */
public final class ReportFragments {

	/** 작품 요약을 한 번에 묻는 수 상한 */
	public static final int MAX_WORKS = 100;

	private ReportFragments() {
	}

	/**
	 * Artwork 몫 — 작품 한 점의 지금 상태.
	 *
	 * @param objectKey 썸네일 키(없으면 원본 키)
	 * @param styleId   대표 화풍. 없으면 null
	 * @param hashtags  해시태그 이름(화풍은 뺀다 — 같은 화풍끼리만 붙어서 판정이 안 된다)
	 */
	public record ReportWork(long artworkId, long creatorId, String status, boolean hidden, String objectKey,
			Long styleId, List<String> hashtags) {
	}

	public record ReportWorkIds(List<Long> artworkIds) {
	}

	public record ReportWorks(List<ReportWork> items) {
	}

	/**
	 * Evaluation 몫. 레이팅 행이 없으면(한 판도 안 치름) 숫자는 0 이다.
	 *
	 * @param matches 오래된 것부터(레이팅이 적용된 순서 {@code processing_sequence})
	 */
	public record ReportRating(long ratingMilli, long wins, long losses, long matchCount, List<ReportMatch> matches) {
	}

	/**
	 * @param myRatingBefore  그 경기 직전 내 레이팅 — 지금 값으로 과거를 말하면 안 된다
	 * @param oppRatingBefore 그 경기 직전 상대 레이팅
	 */
	public record ReportMatch(long voteId, OffsetDateTime at, boolean won, long myRatingBefore, long myRatingAfter,
			long oppArtworkId, long oppRatingBefore) {
	}
}
