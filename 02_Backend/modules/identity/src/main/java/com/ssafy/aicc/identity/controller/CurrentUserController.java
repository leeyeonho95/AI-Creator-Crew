package com.ssafy.aicc.identity.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.application.ProfileImageUrlProvider;
import com.ssafy.aicc.identity.dto.CurrentUserResponse;
import com.ssafy.aicc.identity.dto.UpdateNicknameRequest;
import com.ssafy.aicc.identity.token.TokenSubject;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 세션 사용자 조회·닉네임 수정. {@code /api/users} 아래에서 Identity 서비스로 옮기는 두 경로다.
 *
 * <p>같은 {@code /api/users} 아래의 프로필·설정·지갑·공개 프로필은 다른 도메인 데이터를 조립하므로
 * {@code app} 의 {@code UserController} 에 남는다({@code features/identity/msa-identity-service.md} §3).
 */
@Tag(name = "Users", description = "사용자 API")
@RestController
@RequestMapping("/api/users")
public class CurrentUserController {

	private final CurrentUserQueryService currentUserQueryService;
	private final NicknameService nicknameService;
	private final ProfileImageUrlProvider profileImages;

	public CurrentUserController(
			CurrentUserQueryService currentUserQueryService,
			NicknameService nicknameService,
			ProfileImageUrlProvider profileImages
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.nicknameService = nicknameService;
		this.profileImages = profileImages;
	}

	@Operation(summary = "내 사용자 정보 조회")
	@GetMapping("/me")
	public ApiResponse<CurrentUserResponse> me(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(CurrentUserResponse.from(
				currentUserQueryService.findActiveUser(subject.userId()),
				profileImages.urlOf(subject.userId())));
	}

	@Operation(summary = "내 닉네임 수정")
	@PatchMapping("/me")
	public ApiResponse<CurrentUserResponse> updateMe(
			@AuthenticationPrincipal TokenSubject subject,
			@Valid @RequestBody UpdateNicknameRequest request
	) {
		return ApiResponse.of(CurrentUserResponse.from(
				nicknameService.update(subject.userId(), request.nickname()),
				profileImages.urlOf(subject.userId())));
	}
}
