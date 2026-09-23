package com.ssafy.aicc.evaluation.application;

/**
 * 스타일 선택 화면(SC-06)이 쓰는 스타일별 가용성(api.md 2.1).
 *
 * @param workCount 본인 작품을 뺀 공개 작품 수. 모드 필터는 적용하지 않는다
 * @param maxPairs  만들 수 있는 최대 쌍 수. 한 세션은 작품을 재노출하지 않으므로 절반이다
 * @param reason    시작할 수 없는 이유. 시작할 수 있으면 null이다
 */
public record StyleAvailability(
		long styleTagId,
		String displayName,
		int workCount,
		int maxPairs,
		boolean playable,
		String reason
) {
}
