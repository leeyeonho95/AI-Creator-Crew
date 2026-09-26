package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.pairing.PlayMode;
import com.ssafy.aicc.evaluation.session.PlaySessionState;

/**
 * 세션 시작 결과(api.md 2.3). `targetPairs`가 null이면 "계속" 모드다.
 */
public record PlayStartResponse(
		String sessionId,
		String styleId,
		PlayMode mode,
		Integer targetPairs,
		int donePairs
) {

	public static PlayStartResponse from(PlaySessionState state) {
		return new PlayStartResponse(
				state.sessionId(),
				String.valueOf(state.styleTagId()),
				state.mode(),
				state.targetPairs(),
				state.donePairs());
	}
}
