package com.ssafy.aicc.identity.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.NicknameService;
import com.ssafy.aicc.identity.dto.CurrentUserResponse;
import com.ssafy.aicc.identity.dto.LinkWalletRequest;
import com.ssafy.aicc.identity.dto.MyProfileResponse;
import com.ssafy.aicc.identity.dto.MySettingsResponse;
import com.ssafy.aicc.identity.dto.MyWalletResponse;
import com.ssafy.aicc.identity.dto.UpdateMySettingsRequest;
import com.ssafy.aicc.identity.dto.UpdateNicknameRequest;
import com.ssafy.aicc.identity.service.MyProfileService;
import com.ssafy.aicc.identity.service.MySettingsService;
import com.ssafy.aicc.identity.service.MyWalletService;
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
	private final MyProfileService myProfileService;
	private final MySettingsService mySettingsService;
	private final MyWalletService myWalletService;
	private final WalletLinkOrchestrationService walletLinkOrchestrationService;

	public UserController(
			CurrentUserQueryService currentUserQueryService,
			NicknameService nicknameService,
			WalletLinkOrchestrationService walletLinkOrchestrationService,
			MyProfileService myProfileService,
			MySettingsService mySettingsService,
			MyWalletService myWalletService
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.nicknameService = nicknameService;
		this.walletLinkOrchestrationService = walletLinkOrchestrationService;
		this.myProfileService = myProfileService;
		this.mySettingsService = mySettingsService;
		this.myWalletService = myWalletService;
	}

	@Operation(summary = "내 사용자 정보 조회")
	@GetMapping("/me")
	public ApiResponse<CurrentUserResponse> me(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(CurrentUserResponse.from(
				currentUserQueryService.findActiveUser(subject.userId())));
	}

	/**
	 * 내 프로필 한 건(SC-24).
	 *
	 * <p>이것이 <b>정본 경로</b>다({@code api-specification.md} §5 —
	 * 「권장 기준은 이미 구현된 /api/users/me」).
	 *
	 * <p>프론트는 아직 {@code /api/me/profile} 을 부른다. 그 경로는
	 * {@code MyProfileAliasController} 가 전환 기간 동안만 받는다.
	 */
	@Operation(summary = "내 프로필")
	@GetMapping("/me/profile")
	public ApiResponse<MyProfileResponse> myProfile(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(MyProfileResponse.from(myProfileService.get(subject.userId())));
	}

	@Operation(summary = "내 정보 조회")
	@GetMapping("/me/settings")
	public ApiResponse<MySettingsResponse> mySettings(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(MySettingsResponse.from(mySettingsService.get(subject.userId())));
	}

	/** 보낸 칸만 바꾼다. 화면이 `Partial<Settings>` 를 보내기 때문이다. */
	@Operation(summary = "내 정보 수정")
	@PatchMapping("/me/settings")
	public ApiResponse<MySettingsResponse> updateMySettings(
			@AuthenticationPrincipal TokenSubject subject,
			@Valid @RequestBody UpdateMySettingsRequest request
	) {
		return ApiResponse.of(MySettingsResponse.from(
				mySettingsService.update(subject.userId(), request.toPatch(), request.nickname())));
	}

	/**
	 * 토큰 내역.
	 *
	 * <p>{@code balance} 는 <b>온체인 값</b>이고 행들의 누계가 아니다. 지갑에서 직접 전송하면
	 * 둘이 갈리는데, 잔액의 정본은 체인이다(`wallet-address-design.md`).
	 */
	@Operation(summary = "토큰 내역")
	@GetMapping("/me/wallet")
	public ApiResponse<MyWalletResponse> myWallet(
			@AuthenticationPrincipal TokenSubject subject,
			@RequestParam(required = false) String reason,
			@RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size
	) {
		return ApiResponse.of(MyWalletResponse.from(
				myWalletService.get(subject.userId(), reason, page, size)));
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
