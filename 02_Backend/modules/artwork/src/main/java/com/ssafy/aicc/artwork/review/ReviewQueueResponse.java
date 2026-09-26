package com.ssafy.aicc.artwork.review;

import java.util.List;

/** {@code GET /api/admin/works?tab=…}. 프론트 {@code ReviewQueueSchema} 와 1:1 이다. */
public record ReviewQueueResponse(List<ReviewItemResponse> items, Counts counts) {

	/** @param appeal 이의신청 표가 없어 늘 0 이다 */
	public record Counts(long pending, long appeal, long done) {
	}
}
