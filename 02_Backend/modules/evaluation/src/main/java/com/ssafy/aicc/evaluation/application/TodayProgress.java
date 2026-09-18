package com.ssafy.aicc.evaluation.application;

/**
 * 오늘의 투표 현황(api.md 2.2). 날짜 경계는 KST 자정이다(체인 스펙 6-4).
 * 토큰 값은 Token 연동 전까지 0이며, 그때까지 `limitReached`는 항상 false다.
 */
public record TodayProgress(int pairsDone, long tokensEarned, long dailyRewardCap, boolean limitReached) {

	public static TodayProgress of(int pairsDone) {
		return new TodayProgress(pairsDone, 0L, 0L, false);
	}
}
