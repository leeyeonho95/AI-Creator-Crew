package com.ssafy.aicc.identity.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.token.TokenSubject;
import com.ssafy.aicc.identity.dto.MyProfileResponse;
import com.ssafy.aicc.identity.dto.MySettingsResponse;
import com.ssafy.aicc.identity.dto.MyWalletResponse;
import com.ssafy.aicc.identity.dto.UpdateMySettingsRequest;
import com.ssafy.aicc.identity.service.MyProfileService;
import com.ssafy.aicc.identity.service.MySettingsService;
import com.ssafy.aicc.identity.service.MyWalletService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 전환 기간 동안만 사는 별칭. <b>이 파일은 지우기 위해 있다.</b>
 *
 * <p>정본은 {@code GET /api/users/me/profile}({@link UserController})이다.
 * {@code api-specification.md} §5 가 「내 정보의 권장 기준은 이미 구현된 {@code /api/users/me}」로
 * 확정했고, {@code docs/API_명세서.md} §7.3 의 판정도 「FE 수정」이다.
 *
 * <p>그런데 프론트는 {@code /api/me/profile} 을 부르고 있고, 경로를 옮기는 것은 프론트 팀 일이다.
 * 그때까지 기다리면 <b>내 프로필 화면이 계속 막혀 있다</b> — 백엔드를 다 만들어 놓고도
 * 사용자에게 아무 변화가 없다. 그래서 같은 서비스를 옛 경로에도 걸어 둔다.
 *
 * <p><b>지우는 조건:</b> 프론트가 {@code features/account/api/queries.ts} 의
 * {@code request('/me/profile', …)} 를 {@code '/users/me/profile'} 로 바꾸고 배포되면,
 * 이 파일을 삭제한다. <b>순서가 바뀌면 화면이 다시 막힌다.</b>
 *
 * <p>별도 클래스인 이유는 {@link UserController} 가 {@code /api/users} 에 묶여 있어
 * 거기서는 {@code /api/me} 를 표현할 수 없기 때문이다. 덕분에 <b>파일 하나를 지우면
 * 전환이 끝난다</b> — 다른 코드에는 흔적이 남지 않는다.
 */
@Tag(name = "User", description = "사용자 API (전환기 별칭)")
@RestController
@RequestMapping("/api/me")
class MyProfileAliasController {

	private final MyProfileService myProfileService;
	private final MySettingsService mySettingsService;
	private final MyWalletService myWalletService;

	MyProfileAliasController(
			MyProfileService myProfileService,
			MySettingsService mySettingsService,
			MyWalletService myWalletService
	) {
		this.myProfileService = myProfileService;
		this.mySettingsService = mySettingsService;
		this.myWalletService = myWalletService;
	}

	@Operation(summary = "내 프로필 (전환기 별칭 — /api/users/me/profile 을 쓸 것)", deprecated = true)
	@GetMapping("/profile")
	ApiResponse<MyProfileResponse> myProfile(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(MyProfileResponse.from(myProfileService.get(subject.userId())));
	}

	@Operation(summary = "내 정보 (전환기 별칭)", deprecated = true)
	@GetMapping("/settings")
	ApiResponse<MySettingsResponse> mySettings(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(MySettingsResponse.from(mySettingsService.get(subject.userId())));
	}

	@Operation(summary = "내 정보 수정 (전환기 별칭)", deprecated = true)
	@PatchMapping("/settings")
	ApiResponse<MySettingsResponse> updateMySettings(
			@AuthenticationPrincipal TokenSubject subject,
			@Valid @RequestBody UpdateMySettingsRequest request
	) {
		return ApiResponse.of(MySettingsResponse.from(
				mySettingsService.update(subject.userId(), request.toPatch(), request.nickname())));
	}

	@Operation(summary = "토큰 내역 (전환기 별칭)", deprecated = true)
	@GetMapping("/wallet")
	ApiResponse<MyWalletResponse> myWallet(
			@AuthenticationPrincipal TokenSubject subject,
			@RequestParam(required = false) String reason,
			@RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size
	) {
		return ApiResponse.of(MyWalletResponse.from(
				myWalletService.get(subject.userId(), reason, page, size)));
	}
}
