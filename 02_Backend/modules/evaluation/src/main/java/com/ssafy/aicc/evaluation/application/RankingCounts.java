package com.ssafy.aicc.evaluation.application;

/**
 * 랭킹 집계 결과. 작품 랭킹과 창작자 랭킹이 같은 형태를 쓴다.
 *
 * @param total        자격 항목 총수. 페이지와 무관하다
 * @param beforeCursor 정렬에서 cursor까지의 개수. 이 페이지 첫 항목의 `rank`는 이 값 + 1이다
 */
public record RankingCounts(long total, long beforeCursor) {
}
