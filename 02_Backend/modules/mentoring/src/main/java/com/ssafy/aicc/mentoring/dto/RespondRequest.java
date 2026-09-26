package com.ssafy.aicc.mentoring.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 수락·거절(SC-21).
 *
 * <p><b>거절에는 영수증이 필요하다.</b> 컨트랙트가 {@code decline()} 을 멘토 본인만 부르게
 * 막아서({@code NotMentor}) 릴레이어가 대신 못 한다. 수락은 체인을 안 건드리므로 없어도 된다.
 */
public record RespondRequest(
		@NotNull Boolean accept,
		@Pattern(regexp = "^0x[0-9a-fA-F]{64}$", message = "트랜잭션 해시 형식이 아닙니다.")
		String txHash
) {
}
