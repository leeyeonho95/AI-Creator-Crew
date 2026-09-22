package com.ssafy.aicc.evaluation.game;

/**
 * 판을 열었다. <b>문제는 같이 주지 않는다</b> — 한 번에 내려주면 개발자 도구에서 정답이 보인다.
 *
 * @param total 이 판의 문제 수. 후보가 모자라면 예정보다 적을 수 있고, 0 이면 낼 문제가 없다는 뜻이다
 */
public record GameStartResult(String gameId, int total) {
}
