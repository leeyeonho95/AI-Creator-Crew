package com.ssafy.aicc.artwork.review;

import com.ssafy.aicc.artwork.domain.RejectReason;

import jakarta.validation.constraints.Size;

/**
 * {@code POST /api/admin/works/{workId}/decide}.
 *
 * @param reason 반려 사유. 승인이면 무시하고, <b>반려인데 비어 있으면 거절한다</b> -
 *               사유 없는 반려는 창작자에게 보낼 말이 없다
 * @param note   관리자 메모. 비워도 되지만 라벨만으로는 판단 근거가 안 된다
 */
public record ReviewDecisionRequest(
		boolean approved,
		RejectReason reason,
		@Size(max = 500) String note
) {
}
