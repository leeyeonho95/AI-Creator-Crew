package com.ssafy.aicc.admin.dto;

import java.util.List;

/**
 * {@code GET /api/admin/users}. 프론트 {@code AdminUserListSchema} 와 1:1 이다.
 *
 * @param total 조건에 맞는 전체 건수. <b>{@code items.size()} 와 다를 수 있다</b> - 목록은
 *              한 화면 분량으로 자른다
 */
public record AdminUserListResponse(List<AdminUserResponse> items, long total) {
}
