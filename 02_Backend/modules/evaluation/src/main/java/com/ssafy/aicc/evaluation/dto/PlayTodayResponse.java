package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.TodayProgress;

/**
 * 오늘의 투표 현황(api.md 2.2). 토큰 값은 Token 연동 전까지 0이다.
 */
public record PlayTodayResponse(int pairsDone, long tokensEarned, long dailyRewardCap, boolean limitReached) {

	public static PlayTodayResponse from(TodayProgress progress) {
		return new PlayTodayResponse(
				progress.pairsDone(), progress.tokensEarned(), progress.dailyRewardCap(), progress.limitReached());
	}
}
