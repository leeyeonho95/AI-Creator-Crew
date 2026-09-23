package com.ssafy.aicc.admin.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.admin.dto.AdminStyleStatResponse;
import com.ssafy.aicc.admin.dto.AdminStylesResponse;
import com.ssafy.aicc.admin.dto.StyleActiveRequest;
import com.ssafy.aicc.admin.service.AdminStyleService;
import com.ssafy.aicc.common.api.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 관리자 화풍 관리(SC-32).
 *
 * <p>인증은 {@code SecurityConfig} 가 {@code /api/admin/**} 에 {@code hasRole("ADMIN")} 으로
 * 이미 걸어 두었다. 여기서 다시 검사하지 않는다 - 두 군데서 정하면 한쪽만 고쳐질 때 열린다.
 */
@Tag(name = "Admin Style", description = "관리자 화풍 관리 API")
@RestController
@RequestMapping("/api/admin/styles")
public class AdminStyleController {

	private final AdminStyleService service;

	public AdminStyleController(AdminStyleService service) {
		this.service = service;
	}

	@Operation(summary = "화풍 목록과 운영 지표", description = "분류 이의신청은 표가 없어 늘 빈 목록이다")
	@GetMapping
	public ApiResponse<AdminStylesResponse> list() {
		return ApiResponse.of(service.list());
	}

	@Operation(summary = "화풍 켜고 끄기", description = "삭제는 없다. 지난 기록이 갈 곳이 없다")
	@PostMapping("/{styleId}/active")
	public ApiResponse<AdminStyleStatResponse> setActive(
			@PathVariable("styleId") long styleId,
			@Valid @RequestBody StyleActiveRequest request
	) {
		return ApiResponse.of(service.setActive(styleId, request.isActive()));
	}
}
