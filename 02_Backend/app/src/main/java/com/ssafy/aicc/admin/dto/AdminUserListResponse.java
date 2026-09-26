package com.ssafy.aicc.admin.dto;

import java.util.List;

/**
 * {@code GET /api/admin/users}. 프론트 {@code AdminUserListSchema} 와 1:1 이다.
 *
 * @param total 조건에 맞는 전체 건수. <b>{@code items.size()} 와 다를 수 있다</b> - 목록은
 *              한 화면 분량으로 자른다
 * @param unavailable 응답하지 않아 칸을 비운 조각(결정 #37) — {@code ARTWORK} 면 작품 수가, {@code EVALUATION} 이면 투표·통과율이
 *                    비었다(0 또는 null). 비어 있으면 전부 모았다
 */
public record AdminUserListResponse(List<AdminUserResponse> items, long total, List<String> unavailable) {
}
