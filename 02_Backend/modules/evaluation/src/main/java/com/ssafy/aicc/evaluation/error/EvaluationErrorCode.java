package com.ssafy.aicc.evaluation.error;

import org.springframework.http.HttpStatus;

import com.ssafy.aicc.common.error.ErrorCode;

/**
 * 평가 도메인 오류 코드. 이름과 HTTP 상태는 docs/features/evaluation/api.md 6절과 일치해야 한다.
 */
public enum EvaluationErrorCode implements ErrorCode {

	STYLE_NOT_FOUND(HttpStatus.NOT_FOUND, "스타일을 찾을 수 없습니다."),
	NOT_ENOUGH_ARTWORKS(HttpStatus.CONFLICT, "평가할 작품이 부족합니다."),
	VOTE_SESSION_EXPIRED(HttpStatus.GONE, "투표 세션이 만료되었습니다."),
	VOTE_SESSION_COMPLETED(HttpStatus.CONFLICT, "이미 완료된 투표 세션입니다."),
	PAIR_EXPIRED(HttpStatus.GONE, "만료된 비교 쌍입니다."),
	INVALID_PAIR_SELECTION(HttpStatus.BAD_REQUEST, "선택한 작품이 비교 쌍에 없습니다."),
	PAIR_ALREADY_ANSWERED(HttpStatus.CONFLICT, "이미 선택을 제출한 비교 쌍입니다."),
	GAME_SOURCE_UNAVAILABLE(HttpStatus.CONFLICT, "출제할 수 있는 확정 기록이 없습니다."),
	// 판은 Redis TTL 이라 오래 두면 사라진다. 화면은 이 코드를 보고 시작 화면으로 되돌린다
	GAME_SET_EXPIRED(HttpStatus.GONE, "게임 세션이 만료되었습니다."),
	GAME_QUESTION_ALREADY_ANSWERED(HttpStatus.CONFLICT, "이미 답한 문항입니다."),
	GAME_SET_COMPLETED(HttpStatus.CONFLICT, "이미 완료된 게임입니다."),
	GAME_SET_INCOMPLETE(HttpStatus.CONFLICT, "아직 답하지 않은 문항이 있습니다.");

	private final HttpStatus status;
	private final String message;

	EvaluationErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public HttpStatus status() {
		return status;
	}

	@Override
	public String message() {
		return message;
	}
}
