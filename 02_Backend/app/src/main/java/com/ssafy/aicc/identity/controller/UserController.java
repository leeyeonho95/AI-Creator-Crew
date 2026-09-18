package com.ssafy.aicc.identity.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.dto.CurrentUserResponse;
import com.ssafy.aicc.identity.dto.LinkWalletRequest;
import com.ssafy.aicc.identity.dto.UpdateNicknameRequest;
import com.ssafy.aicc.identity.service.WalletLinkOrchestrationService;
import com.ssafy.aicc.identity.token.TokenSubject;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Users", description = "사용자 API")
@RestController
@RequestMapping("/api/users")
public class UserController {

	private final CurrentUserQueryService currentUserQueryService;
	private final NicknameService nicknameService;
	private final WalletLinkOrchestrationService walletLinkOrchestrationService;

	public UserController(
			CurrentUserQueryService currentUserQueryService,
			NicknameService nicknameService,
			WalletLinkOrchestrationService walletLinkOrchestrationService
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.nicknameService = nicknameService;
		this.walletLinkOrchestrationService = walletLinkOrchestrationService;
	}

	@Operation(summary = "내 사용자 정보 조회")
	@GetMapping("/me")
	public ApiResponse<CurrentUserResponse> me(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(CurrentUserResponse.from(
				currentUserQueryService.findActiveUser(subject.userId())));
	}

	@Operation(summary = "내 닉네임 수정")
	@PatchMapping("/me")
	public ApiResponse<CurrentUserResponse> updateMe(
			@AuthenticationPrincipal TokenSubject subject,
			@Valid @RequestBody UpdateNicknameRequest request
	) {
		return ApiResponse.of(CurrentUserResponse.from(
				nicknameService.update(subject.userId(), request.nickname())));
	}

	@Operation(summary = "내 지갑 연결")
	@PatchMapping("/me/wallet")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void linkWallet(
			@AuthenticationPrincipal TokenSubject subject,
			@Valid @RequestBody LinkWalletRequest request
	) {
		walletLinkOrchestrationService.link(subject.userId(), request.walletAddress());
	}
}
