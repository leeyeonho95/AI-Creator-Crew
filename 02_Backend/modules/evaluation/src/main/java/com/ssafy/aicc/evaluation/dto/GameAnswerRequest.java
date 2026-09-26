package com.ssafy.aicc.evaluation.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 고른 보기. 두 게임이 같은 본문을 쓴다 — 레이팅 게임은 「높아 보이는 쪽」, 프롬프트 게임은
 * 「지문의 결과물 같은 것」이고, 어느 쪽이든 고른 것은 작품 하나다.
 *
 * <p><b>문항 번호를 안 받는다.</b> 받으면 답을 아는 문제로 되돌아가 토큰을 다시 벌 수 있다.
 * 커서는 서버가 쥔다.
 */
public record GameAnswerRequest(@NotBlank(message = "고른 작품이 없습니다.") String workId) {
}
