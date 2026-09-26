package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;

/**
 * 판이 끝났을 때의 실제 토큰 지급 결과(결정 #33). 채점 점수({@code earned}·{@code totalEarned})와 따로 둔다 — 점수는 맞힌 만큼
 * 나오지만 토큰은 제재·지갑 없음·장애로 보류될 수 있다. 칸 이름과 사유 코드는 투표 완료 응답과 같다.
 *
 * @param tokensEarned   이번 판으로 확정된 토큰. 아직 체인 확정 전이거나 보류면 0
 * @param withheldReason 보류 사유({@code REWARD_SANCTIONED}·{@code WALLET_NOT_LINKED}·{@code REWARD_PENDING}·
 *                       {@code REWARD_STATUS_UNKNOWN} 등). 정상 지급이면 null
 */
public record GameRewardResponse(long tokensEarned, String withheldReason) {

	static GameRewardResponse from(RewardOutcome outcome) {
		return outcome == null ? null : new GameRewardResponse(outcome.tokensEarned(), outcome.withheldReason());
	}
}
