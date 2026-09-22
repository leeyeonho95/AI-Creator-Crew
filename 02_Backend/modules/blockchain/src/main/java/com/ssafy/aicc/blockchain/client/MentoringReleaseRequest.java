package com.ssafy.aicc.blockchain.client;

/**
 * 멘토링 지급 요청(리스너 {@code POST /ops/mentoring/release}).
 *
 * <p><b>예치·거절과 달리 이것만 릴레이어가 서명한다.</b> 「답변이 실제로 등록됐는가」는
 * 오프체인 사실이라 온체인에서 증명할 수 없다 — {@code ORACLE_ROLE} 이 그 판정을 대신한다.
 *
 * @param requestId 컨트랙트가 발급한 번호. <b>우리가 만들지 않는다</b> — 사용자의
 *                  {@code request()} 가 낸 {@code Requested} 이벤트에서 읽어 저장해 둔 값이다.
 *                  같은 id 로 두 번 부르면 앞선 예치금이 영구히 잠긴다
 */
public record MentoringReleaseRequest(long requestId) {
}
