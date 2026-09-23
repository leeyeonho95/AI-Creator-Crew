package com.ssafy.aicc.identity.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.config.security.AuthCookieService;
import com.ssafy.aicc.identity.application.CurrentUserQueryService;
import com.ssafy.aicc.identity.application.CurrentUserResult;
import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.application.LocalAccountService;
import com.ssafy.aicc.identity.dto.AuthResultResponse;
import com.ssafy.aicc.identity.dto.HandleAvailabilityResponse;
import com.ssafy.aicc.identity.dto.LoginRequest;
import com.ssafy.aicc.identity.dto.SignupRequest;
import com.ssafy.aicc.identity.service.ProfileImageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/**
 * 아이디·비밀번호 가입과 로그인.
 *
 * <p>{@code /api/auth/**} 는 SecurityConfig 에서 permitAll 이지만 <b>CSRF 는 걸려 있다</b> -
 * 상태를 바꾸는 요청이라 {@code X-XSRF-TOKEN} 헤더가 필요하다. 화면은 클라이언트가 이미
 * 붙이고 있으므로 따로 할 일이 없다.
 *
 * <p>{@code LocalAuthController} 와 다르다. 그쪽은 {@code @Profile("local")} 개발용이고
 * 공유 키 하나로 고정 계정에 들어간다.
 */
@Tag(name = "Authentication", description = "아이디·비밀번호 인증 API")
@RestController
@RequestMapping("/api/auth")
public class LocalAccountController {

	private final LocalAccountService accountService;
	private final CurrentUserQueryService currentUserQueryService;
	private final AuthCookieService cookieService;
	private final ProfileImageService profileImageService;

	public LocalAccountController(
			LocalAccountService accountService,
			CurrentUserQueryService currentUserQueryService,
			AuthCookieService cookieService,
			ProfileImageService profileImageService
	) {
		this.accountService = accountService;
		this.currentUserQueryService = currentUserQueryService;
		this.cookieService = cookieService;
		this.profileImageService = profileImageService;
	}

	@Operation(summary = "아이디 사용 가능 여부 확인")
	@GetMapping("/check-id")
	public ApiResponse<HandleAvailabilityResponse> checkId(@RequestParam String value) {
		return ApiResponse.of(HandleAvailabilityResponse.of(accountService.isHandleAvailable(value)));
	}

	@Operation(summary = "아이디·비밀번호 가입. 성공하면 바로 로그인 상태가 된다")
	@PostMapping("/signup")
	public ApiResponse<AuthResultResponse> signup(
			@Valid @RequestBody SignupRequest request,
			HttpServletResponse response
	) {
		ExternalLoginResult result = accountService.signup(
				request.handle(),
				request.password(),
				request.nickname(),
				false
		);
		return respond(result, response);
	}

	@Operation(summary = "아이디·비밀번호 로그인")
	@PostMapping("/login")
	public ApiResponse<AuthResultResponse> login(
			@Valid @RequestBody LoginRequest request,
			HttpServletResponse response
	) {
		ExternalLoginResult result = accountService.login(
				request.handle(),
				request.password(),
				request.remember()
		);
		return respond(result, response);
	}

	/**
	 * 쿠키를 심고 {@code me} 를 채워 돌려준다.
	 *
	 * <p>가입·로그인 결과에는 닉네임·지갑이 없어서 사용자를 한 번 더 읽는다. 화면이 이 응답을
	 * 세션 캐시에 그대로 넣으므로 {@code /api/users/me} 와 같은 모양이어야 한다.
	 */
	private AuthResultResponse respondBody(ExternalLoginResult result) {
		CurrentUserResult me = currentUserQueryService.findActiveUser(result.identity().userId());
		// 이 응답이 세션 캐시에 그대로 들어간다. 사진을 빼면 로그인 직후 네브바 아바타가 빈다
		return AuthResultResponse.of(
				me, profileImageService.urlOf(me.userId()), result.identity().newlyCreated());
	}

	private ApiResponse<AuthResultResponse> respond(ExternalLoginResult result, HttpServletResponse response) {
		cookieService.write(response, result.tokens());
		return ApiResponse.of(respondBody(result));
	}
}
