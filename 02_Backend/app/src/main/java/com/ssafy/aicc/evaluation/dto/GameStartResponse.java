package com.ssafy.aicc.evaluation.dto;

import com.ssafy.aicc.evaluation.game.GameStartResult;

/**
 * 판을 열었다. 화면은 이 둘로 「1 / {total}」을 그리고, 이어하기를 위해 {@code gameId} 를
 * 브라우저에 적어 둔다.
 */
public record GameStartResponse(String gameId, int total) {

	public static GameStartResponse from(GameStartResult result) {
		return new GameStartResponse(result.gameId(), result.total());
	}
}
