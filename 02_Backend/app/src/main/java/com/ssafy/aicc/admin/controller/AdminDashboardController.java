package com.ssafy.aicc.admin.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.admin.dto.AdminDashboardResponse;
import com.ssafy.aicc.admin.service.AdminDashboardService;
import com.ssafy.aicc.common.api.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 운영 콘솔(SC-29).
 *
 * <p>인증은 {@code SecurityConfig} 가 {@code /api/admin/**} 에 {@code hasRole("ADMIN")} 으로
 * 이미 걸어 두었다. 여기서 다시 검사하지 않는다 - 두 군데서 정하면 한쪽만 고쳐질 때 열린다.
 */
@Tag(name = "Admin Dashboard", description = "관리자 운영 콘솔 API")
@RestController
@RequestMapping("/api/admin/dashboard")
public class AdminDashboardController {

	private final AdminDashboardService service;

	public AdminDashboardController(AdminDashboardService service) {
		this.service = service;
	}

	@Operation(summary = "운영 요약", description = "대기열·오늘 활동·화풍 지표·제재 목록·시즌")
	@GetMapping
	public ApiResponse<AdminDashboardResponse> load() {
		return ApiResponse.of(service.load());
	}
}
