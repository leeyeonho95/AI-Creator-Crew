package com.ssafy.aicc.studio.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * @param txHash {@code CrewToken.spend()} 트랜잭션 해시. 0x + 64 hex.
 *               <b>모양을 먼저 거른다</b> — 아무 문자열이나 들어오면 RPC 를 한 번 낭비한다
 */
public record StudioSettleRequest(
		@NotBlank
		@Pattern(regexp = "^0x[0-9a-fA-F]{64}$", message = "트랜잭션 해시 형식이 아닙니다.")
		String txHash
) {
}
