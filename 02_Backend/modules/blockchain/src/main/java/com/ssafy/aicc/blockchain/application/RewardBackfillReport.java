package com.ssafy.aicc.blockchain.application;

/**
 * 소급 지급 한 회차의 결과.
 *
 * @param targets   되살릴 대상으로 고른 수
 * @param submitted listener 가 202 를 준 수. <b>지급 확정은 아니다</b> — 영수증 폴링이 확정한다
 * @param skipped   고른 뒤 상태가 바뀌어 건너뛴 수
 * @param failed    거절·불명·예외
 */
public record RewardBackfillReport(int targets, int submitted, int skipped, int failed) {

	public boolean hasRemaining() {
		return targets > 0;
	}

	@Override
	public String toString() {
		return "대상 %d · 제출 %d · 건너뜀 %d · 실패 %d".formatted(targets, submitted, skipped, failed);
	}
}
