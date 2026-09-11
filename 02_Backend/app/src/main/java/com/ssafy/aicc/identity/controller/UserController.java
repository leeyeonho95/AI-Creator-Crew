package com.ssafy.aicc.identity.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.dto.CurrentUserResponse;
import com.ssafy.aicc.identity.token.TokenSubject;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Users", description = "사용자 API")
@RestController
@RequestMapping("/api/users")
public class UserController {

	private final CurrentUserQueryService currentUserQueryService;

	public UserController(CurrentUserQueryService currentUserQueryService) {
		this.currentUserQueryService = currentUserQueryService;
	}

	@Operation(summary = "내 사용자 정보 조회")
	@GetMapping("/me")
	public ApiResponse<CurrentUserResponse> me(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(CurrentUserResponse.from(
				currentUserQueryService.findActiveUser(subject.userId())));
	}
}
