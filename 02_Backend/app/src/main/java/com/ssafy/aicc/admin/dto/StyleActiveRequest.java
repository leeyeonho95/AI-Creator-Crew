package com.ssafy.aicc.admin.dto;

import jakarta.validation.constraints.NotNull;

/**
 * {@code POST /api/admin/styles/{styleId}/active}.
 *
 * <p>끄고 켜는 것만 받는다. <b>삭제는 없다</b> - 화풍을 지우면 그 화풍에 쌓인 레이팅과 시즌
 * 기록이 갈 곳이 없다.
 */
public record StyleActiveRequest(@NotNull Boolean isActive) {
}
