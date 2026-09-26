package com.ssafy.aicc.mentoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 멘토링 요청(SC-20).
 *
 * <p><b>{@code txHash} 가 핵심이다.</b> 예치는 멘티가 직접 서명한다
 * ({@code MentoringEscrow.request()} 가 {@code _pull(msg.sender, price)} 로 호출자의 토큰을
 * 끌어간다). 서버가 대신 못 하므로 화면이 서명하고 그 영수증을 가져온다.
 *
 * <p>{@code styleId} 는 받지만 <b>쓰지 않는다.</b> 화면이 고른 값과 체인에 박힌 값이 다르면
 * 체인이 맞다 — 예치된 금액이 그 화풍의 단가이기 때문이다. 받는 이유는 화면 계약이라서다.
 */
public record MentorAskRequest(
		@NotBlank String mentorId,
		/** 질문에 붙인 작품. 안 붙일 수도 있다 */
		String workId,
		@NotBlank @Size(max = 2000) String question,
		String styleId,
		@NotBlank
		@Pattern(regexp = "^0x[0-9a-fA-F]{64}$", message = "트랜잭션 해시 형식이 아닙니다.")
		String txHash
) {
}
