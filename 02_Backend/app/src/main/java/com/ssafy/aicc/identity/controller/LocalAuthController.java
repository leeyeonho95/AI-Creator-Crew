package com.ssafy.aicc.identity.controller;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.config.security.AuthCookieService;
import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.dto.LocalLoginRequest;
import com.ssafy.aicc.identity.dto.LoginResponse;
import com.ssafy.aicc.identity.service.LocalAuthenticationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@Profile("local")
@Tag(name = "Local Authentication", description = "local profile 전용 개발 인증 API")
@RestController
@RequestMapping("/api/auth/local")
public class LocalAuthController {

	private final LocalAuthenticationService authenticationService;
	private final AuthCookieService cookieService;

	public LocalAuthController(
			LocalAuthenticationService authenticationService,
			AuthCookieService cookieService
	) {
		this.authenticationService = authenticationService;
		this.cookieService = cookieService;
	}

	@Operation(summary = "로컬 개발 로그인")
	@PostMapping("/login")
	public ApiResponse<LoginResponse> login(
			@Valid @RequestBody LocalLoginRequest request,
			HttpServletResponse response
	) {
		ExternalLoginResult result = authenticationService.login(request.key(), request.rememberMe());
		cookieService.write(response, result.tokens());
		return ApiResponse.of(LoginResponse.from(result));
	}
}
