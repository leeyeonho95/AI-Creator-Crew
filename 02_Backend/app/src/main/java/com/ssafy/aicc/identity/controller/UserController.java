package com.ssafy.aicc.identity.controller;

import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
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
import com.ssafy.aicc.identity.dto.PublicProfileResponse;
import com.ssafy.aicc.identity.dto.UpdateMySettingsRequest;
import com.ssafy.aicc.identity.dto.UpdateNicknameRequest;
import com.ssafy.aicc.identity.service.MyProfileService;
import com.ssafy.aicc.identity.service.MySettingsService;
import com.ssafy.aicc.identity.service.ProfileImageService;
import com.ssafy.aicc.identity.service.PublicProfileService;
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
	private final ProfileImageService profileImageService;
	private final PublicProfileService publicProfileService;
	private final WalletLinkOrchestrationService walletLinkOrchestrationService;

	public UserController(
			CurrentUserQueryService currentUserQueryService,
			NicknameService nicknameService,
			WalletLinkOrchestrationService walletLinkOrchestrationService,
			MyProfileService myProfileService,
			MySettingsService mySettingsService,
			MyWalletService myWalletService,
			PublicProfileService publicProfileService,
			ProfileImageService profileImageService
	) {
		this.currentUserQueryService = currentUserQueryService;
		this.nicknameService = nicknameService;
		this.walletLinkOrchestrationService = walletLinkOrchestrationService;
		this.myProfileService = myProfileService;
		this.mySettingsService = mySettingsService;
		this.myWalletService = myWalletService;
		this.publicProfileService = publicProfileService;
		this.profileImageService = profileImageService;
	}

	@Operation(summary = "내 사용자 정보 조회")
	@GetMapping("/me")
	public ApiResponse<CurrentUserResponse> me(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(CurrentUserResponse.from(
				currentUserQueryService.findActiveUser(subject.userId()),
				profileImageService.urlOf(subject.userId())));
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
	 * 프로필 사진 지우기.
	 *
	 * <p><b>설정 PATCH 에 넣지 않는다.</b> 거기서 null 은 「안 바꾼다」는 뜻이라 「비운다」와
	 * 구분되지 않는다. 화면이 스위치 하나만 보내도 이 칸은 null 로 들어오므로, 그걸 지우기로
	 * 읽으면 <b>토글을 누를 때마다 사진이 날아간다.</b> 자세한 이유는
	 * {@code MySettingsQuery#clearProfileImage} 주석에 있다.
	 *
	 * <p>올리기(POST)가 나중에 같은 주소에 붙는다.
	 */
	/**
	 * 프로필 사진 올리기.
	 *
	 * <p><b>작품처럼 presigned 3단계로 하지 않는다.</b> 그건 10MB 짜리를 우리 서버에 안 태우려는
	 * 것인데 얼굴 사진은 2MB 이하다. 3단계로 만들면 화면의 「고르는 즉시 올린다」가 깨진다.
	 *
	 * <p>바뀐 설정 전체를 돌려준다 — 주소만 주면 화면이 한 번 더 왕복하는 사이 옛 사진이 남는다.
	 */
	@Operation(summary = "프로필 사진 올리기")
	@PostMapping(value = "/me/profile-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ApiResponse<MySettingsResponse> uploadProfileImage(
			@AuthenticationPrincipal TokenSubject subject,
			@RequestPart("file") MultipartFile file
	) throws IOException {
		return ApiResponse.of(MySettingsResponse.from(
				profileImageService.upload(subject.userId(), file.getBytes(), file.getContentType())));
	}

	@Operation(summary = "프로필 사진 지우기")
	@DeleteMapping("/me/profile-image")
	public ApiResponse<MySettingsResponse> clearProfileImage(@AuthenticationPrincipal TokenSubject subject) {
		return ApiResponse.of(MySettingsResponse.from(
				mySettingsService.clearProfileImage(subject.userId())));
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
				nicknameService.update(subject.userId(), request.nickname()),
				profileImageService.urlOf(subject.userId())));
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

	/**
	 * 남에게 보이는 프로필(SC-25). <b>로그인 없이 열린다.</b>
	 *
	 * <p><b>경로 변수 이름을 반드시 적는다.</b> 생략하면 `-parameters` 로 컴파일된 모듈에서만
	 * 동작한다. app 은 부트 플러그인이 붙어 있어 지금은 되지만, 여기만 규칙을 달리 둘 이유가 없다.
	 *
	 * <p><b>`/me` 보다 뒤에 선언해도 안전하다</b> — 스프링은 변수 패턴보다 고정 문자열을 먼저
	 * 고른다. 다만 보안 설정에서는 `/api/users/*` 공개보다 `/api/users/me` 인증을
	 * <b>앞에</b> 둬야 한다. 순서가 뒤집히면 내 정보가 비로그인에 열린다.
	 *
	 * <p>공개를 꺼둔 사람은 404 다. 403 을 주면 「있는데 숨겼다」가 새어 나간다.
	 */
	@Operation(summary = "공개 프로필")
	@GetMapping("/{userId}")
	public ApiResponse<PublicProfileResponse> publicProfile(@PathVariable("userId") long userId) {
		return ApiResponse.of(PublicProfileResponse.from(publicProfileService.get(userId)));
	}
}
