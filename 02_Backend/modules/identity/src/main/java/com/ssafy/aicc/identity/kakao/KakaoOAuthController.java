package com.ssafy.aicc.identity.kakao;

import java.net.URI;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.oauth.OAuthLoginFlow;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;

@Tag(name = "Kakao Authentication", description = "Kakao OAuth 2.0 로그인 API")
@RestController
@RequestMapping("/api/auth/kakao")
public class KakaoOAuthController {

	private static final String STATE_COOKIE = "AICC_KAKAO_OAUTH_STATE";
	private static final String COOKIE_PATH = "/api/auth/kakao";

	private final KakaoOAuthProperties properties;
	private final KakaoAuthenticationProvider authenticationProvider;
	private final OAuthLoginFlow loginFlow;

	public KakaoOAuthController(
			KakaoOAuthProperties properties,
			KakaoAuthenticationProvider authenticationProvider,
			OAuthLoginFlow loginFlow
	) {
		this.properties = properties;
		this.authenticationProvider = authenticationProvider;
		this.loginFlow = loginFlow;
	}

	@Operation(summary = "Kakao 로그인 시작")
	@GetMapping("/login")
	public ResponseEntity<Void> login(
			@RequestParam(name = "nickname", required = false) String nickname,
			@RequestParam(name = "rememberMe", defaultValue = "false") boolean rememberMe,
			HttpServletResponse response
	) {
		requireConfigured();
		String state = loginFlow.begin(
				AuthProvider.KAKAO, nickname, rememberMe, STATE_COOKIE, COOKIE_PATH, response);
		URI location = UriComponentsBuilder.fromUriString(properties.authorizationUri())
				.queryParam("client_id", properties.clientId())
				.queryParam("redirect_uri", properties.redirectUri())
				.queryParam("response_type", "code")
				.queryParam("state", state)
				.build().encode().toUri();
		return ResponseEntity.status(302).location(location).build();
	}

	@Operation(summary = "Kakao 로그인 callback", hidden = true)
	@GetMapping("/callback")
	public ResponseEntity<Void> callback(
			@RequestParam(name = "code", required = false) String code,
			@RequestParam(name = "state", required = false) String state,
			@RequestParam(name = "error", required = false) String error,
			@RequestParam(name = "error_description", required = false) String errorDescription,
			@CookieValue(name = STATE_COOKIE, required = false) String cookieState,
			HttpServletResponse response
	) {
		return loginFlow.callback(
				AuthProvider.KAKAO, code, state, error, errorDescription, cookieState,
				STATE_COOKIE, COOKIE_PATH, properties.loginSuccessUri(), properties.loginFailureUri(),
				IdentityErrorCode.KAKAO_AUTHENTICATION_FAILED,
				value -> authenticationProvider.authenticate(new KakaoAuthorizationCode(value)), response);
	}

	private void requireConfigured() {
		if (!properties.configured()) {
			throw new IllegalStateException("Kakao OAuth credentials are not configured");
		}
	}
}
