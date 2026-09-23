package com.ssafy.aicc.identity.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.identity.application.TokenRefreshService;
import com.ssafy.aicc.identity.web.AuthCookieService;
import com.ssafy.aicc.identity.dto.TokenRefreshResponse;
import com.ssafy.aicc.identity.token.InvalidAuthTokenException;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final JwtAuthTokenService tokenService;
	private final TokenRefreshService tokenRefreshService;
	private final AuthCookieService cookieService;

	public AuthController(
			JwtAuthTokenService tokenService,
			TokenRefreshService tokenRefreshService,
			AuthCookieService cookieService
	) {
		this.tokenService = tokenService;
		this.tokenRefreshService = tokenRefreshService;
		this.cookieService = cookieService;
	}

	@PostMapping("/refresh")
	public ApiResponse<TokenRefreshResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
		String refreshToken = cookieService.refreshToken(request)
				.orElseThrow(() -> new InvalidAuthTokenException("Refresh token is required"));
		IssuedTokenPair tokens = tokenRefreshService.refresh(refreshToken);
		cookieService.write(response, tokens);
		return ApiResponse.of(new TokenRefreshResponse(tokens.accessExpiresAt()));
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(HttpServletRequest request, HttpServletResponse response) {
		cookieService.refreshToken(request).ifPresent(token -> {
			try {
				tokenService.revoke(token);
			} catch (InvalidAuthTokenException ignored) {
				// Logout remains idempotent when the client has an expired or already revoked token.
			}
		});
		cookieService.clear(response);
	}
}
