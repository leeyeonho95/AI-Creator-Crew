package com.ssafy.aicc.studio.service;

/**
 * 정산 결과(프론트 `SettleAckSchema`).
 *
 * <p><b>PENDING 은 실패가 아니다.</b> 소각 트랜잭션이 아직 블록에 안 들어간 상태다. 화면은
 * 낙관적으로 넘어가고 잔액만 서버 값으로 정정한다 — 사용자는 이미 서명을 마쳤고 그림도
 * 받았으므로, 여기서 오류를 띄우면 다 끝난 일을 실패로 보여주게 된다.
 *
 * @param balanceAfterSpend 지금 쓸 수 있는 금액. 체인을 모르거나 지갑이 없으면 null 이다
 */
public record StudioSettleView(Status status, Long balanceAfterSpend) {

	public enum Status {
		CONFIRMED,
		PENDING
	}

	public static StudioSettleView confirmed(Long balanceAfterSpend) {
		return new StudioSettleView(Status.CONFIRMED, balanceAfterSpend);
	}

	public static StudioSettleView pending(Long balanceAfterSpend) {
		return new StudioSettleView(Status.PENDING, balanceAfterSpend);
	}
}
