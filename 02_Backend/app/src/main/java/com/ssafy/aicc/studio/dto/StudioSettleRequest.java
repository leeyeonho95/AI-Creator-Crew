package com.ssafy.aicc.studio.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * 정산 요청 본문.
 *
 * <p><b>서버가 스스로 알아낼 수 없어서 필요하다.</b> `CrewToken` 의 {@code Spent} 이벤트에는
 * 요청 식별자가 없다({@code from}·{@code amount}·{@code reason} 뿐). 체인만 봐서는 이 소각이
 * 어느 생성 건인지 특정할 방법이 없으므로 화면이 jobId 와 함께 보고한다.
 */
public record StudioSettleRequest(
		@Schema(description = "CrewToken.spend() 트랜잭션 해시", example = "0xabc…")
		@NotBlank String txHash
) {
}
