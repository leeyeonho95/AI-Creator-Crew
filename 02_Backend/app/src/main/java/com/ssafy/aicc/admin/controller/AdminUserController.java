package com.ssafy.aicc.admin.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.admin.dto.AdminUserListResponse;
import com.ssafy.aicc.admin.service.AdminUserService;
import com.ssafy.aicc.common.api.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 관리자 유저 조회(SC-31).
 *
 * <p>인증은 {@code SecurityConfig} 가 {@code /api/admin/**} 에 {@code hasRole("ADMIN")} 으로
 * 이미 걸어 두었다. 여기서 다시 검사하지 않는다 - 두 군데서 정하면 한쪽만 고쳐질 때 열린다.
 */
@Tag(name = "Admin User", description = "관리자 유저 조회·제재 API")
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

	private final AdminUserService service;

	public AdminUserController(AdminUserService service) {
		this.service = service;
	}

	@Operation(summary = "유저 목록 조회", description = "닉네임·아이디 검색과 상태 필터")
	@GetMapping
	public ApiResponse<AdminUserListResponse> list(
			@RequestParam(required = false) String q,
			@RequestParam(required = false) String filter
	) {
		return ApiResponse.of(service.list(q, filter));
	}
}
