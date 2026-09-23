package com.ssafy.aicc.identity.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.dto.NicknameAvailabilityResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Authentication", description = "인증 준비 API")
@RestController
@RequestMapping("/api/auth")
public class NicknameAvailabilityController {

	private final NicknameService nicknameService;

	public NicknameAvailabilityController(NicknameService nicknameService) {
		this.nicknameService = nicknameService;
	}

	@Operation(summary = "닉네임 사용 가능 여부 확인")
	@GetMapping("/check-nickname")
	public ApiResponse<NicknameAvailabilityResponse> checkNickname(@RequestParam(name = "value") String value) {
		return ApiResponse.of(NicknameAvailabilityResponse.of(nicknameService.isAvailable(value)));
	}
}
