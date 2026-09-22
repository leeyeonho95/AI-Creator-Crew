package com.ssafy.aicc.mentoring.domain;

/**
 * 멘토링 한 건의 상태(프론트 `MentoringStatusSchema` 와 같은 철자).
 *
 * <p><b>돈이 어디 있는지가 곧 상태다.</b>
 *
 * <pre>
 *   PENDING    예치됨 · 멘토 응답 대기        토큰은 에스크로
 *   ACCEPTED   멘토가 수락 · 답변 작성 중      토큰은 에스크로
 *   ANSWERED   답변 완료                     토큰은 멘토에게
 *   DECLINED   멘토가 거절                   토큰은 요청자에게 돌아감
 *   EXPIRED    72시간 초과 · 자동 반환         토큰은 요청자에게 돌아감
 * </pre>
 */
public enum MentoringStatus {
	PENDING,
	ACCEPTED,
	ANSWERED,
	DECLINED,
	EXPIRED;

	/** 아직 답을 기다리는 중인가. 하루 한도와 응답률이 이걸 센다. */
	public boolean isOpen() {
		return this == PENDING || this == ACCEPTED;
	}
}
