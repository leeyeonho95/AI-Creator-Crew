package com.ssafy.aicc.blockchain.client;

/**
 * 멘토링 예치금 반환 요청(리스너 {@code POST /ops/mentoring/refund}).
 *
 * <p><b>때가 안 됐으면 우리도 못 누른다.</b> 컨트랙트가 마감 경과를 {@code DeadlineNotExpired}
 * 로 막는다. 그래서 릴레이어가 대신 눌러도 안전하다 — 우리가 할 수 있는 일은 「때가 된 것을
 * 대신 눌러주는 것」뿐이다.
 *
 * <p>대신 눌러주는 이유는 멘티가 알아채고 눌러야 돈이 돌아오는 구조가 나쁘기 때문이다.
 */
public record MentoringRefundRequest(long requestId) {
}
