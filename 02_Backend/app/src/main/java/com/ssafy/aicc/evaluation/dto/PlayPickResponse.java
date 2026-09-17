package com.ssafy.aicc.evaluation.dto;

/**
 * 선택 제출 결과(api.md 2.5). 갱신된 Rating은 싣지 않는다. 경기 10회 미만 작품의 점수가 노출되면
 * RTG-02(측정 중 비공개)를 우회하기 때문이다. Rating 변화는 local 검증 API에만 있다.
 *
 * @param donePairs 이 세션에 저장된 투표 수. `play_sessions.completed_pairs`가 정본이다
 */
public record PlayPickResponse(int donePairs) {
}
