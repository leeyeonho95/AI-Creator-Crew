package com.ssafy.aicc.artwork.domain;

/**
 * 반려 사유. 프론트 {@code RejectReasonSchema} 와 같은 목록이고 순서까지 같다.
 *
 * <p><b>자유 입력이 아니다.</b> 사유가 창작자에게 그대로 가고 이의신청 때 판단 근거가 되므로,
 * 집계할 수 있는 값이어야 한다. 덧붙일 말은 {@code note} 에 적는다.
 */
public enum RejectReason {
	SEXUAL,
	VIOLENCE,
	HATE,
	COPYRIGHT,
	NOT_AI,
	DUPLICATE,
	OTHER
}
