package com.ssafy.aicc.admin.dto;

import com.ssafy.aicc.identity.domain.UserSanctionStatus;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * {@code POST /api/admin/users/{handle}/sanction}.
 *
 * <p>프론트는 지금 {@code status} 만 보낸다({@code useSanctionUser}). {@code note} 는 옵션으로
 * 열어 둔다 - 판정 근거를 적을 자리가 화면에 생기면 그때 같이 보내면 되고, 그때까지는 빈 문자열이다.
 */
public record SanctionRequest(
		@NotNull UserSanctionStatus status,
		@Size(max = 500) String note
) {
}
