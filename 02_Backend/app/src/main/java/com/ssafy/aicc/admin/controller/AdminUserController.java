package com.ssafy.aicc.admin.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.admin.dto.AdminUserListResponse;
import com.ssafy.aicc.admin.dto.AdminUserResponse;
import com.ssafy.aicc.admin.dto.SanctionRequest;
import com.ssafy.aicc.admin.service.AdminUserService;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 관리자 유저 조회·제재(SC-31).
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

	@Operation(
			summary = "제재 단계 지정",
			description = "판정을 기록한다. 단계별 집행은 아직 붙어 있지 않다."
	)
	@PostMapping("/{handle}/sanction")
	public ApiResponse<AdminUserResponse> sanction(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable("handle") String handle,
			@Valid @RequestBody SanctionRequest request
	) {
		return ApiResponse.of(service.sanction(principal.userId(), handle, request));
	}
}
