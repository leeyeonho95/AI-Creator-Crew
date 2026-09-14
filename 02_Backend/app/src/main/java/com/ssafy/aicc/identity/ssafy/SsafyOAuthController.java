package com.ssafy.aicc.identity.ssafy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.config.security.AuthCookieProperties;
import com.ssafy.aicc.config.security.AuthCookieService;
import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.application.ExternalLoginService;
import com.ssafy.aicc.identity.dto.LoginResponse;
import com.ssafy.aicc.identity.error.IdentityErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;

@Tag(name = "SSAFY Authentication", description = "SSAFY OAuth 2.0 로그인 API")
@RestController
@RequestMapping("/api/auth/ssafy")
public class SsafyOAuthController {

	private static final String STATE_COOKIE = "AICC_SSAFY_OAUTH_STATE";
	private static final String COOKIE_PATH = "/api/auth/ssafy";

	private final SsafyOAuthProperties properties;
	private final SsafyLoginStateService stateService;
	private final SsafyAuthenticationProvider authenticationProvider;
	private final ExternalLoginService loginService;
	private final AuthCookieService authCookieService;
	private final AuthCookieProperties cookieProperties;

	public SsafyOAuthController(
			SsafyOAuthProperties properties,
			SsafyLoginStateService stateService,
			SsafyAuthenticationProvider authenticationProvider,
			ExternalLoginService loginService,
			AuthCookieService authCookieService,
			AuthCookieProperties cookieProperties
	) {
		this.properties = properties;
		this.stateService = stateService;
		this.authenticationProvider = authenticationProvider;
		this.loginService = loginService;
		this.authCookieService = authCookieService;
		this.cookieProperties = cookieProperties;
	}

	@Operation(summary = "SSAFY 로그인 시작")
	@GetMapping("/login")
	public ResponseEntity<Void> login(
			@RequestParam(required = false) String nickname,
			@RequestParam(defaultValue = "false") boolean rememberMe,
			HttpServletResponse response
	) {
		requireConfigured();
		String state = stateService.create(nickname, rememberMe);
		response.addHeader(HttpHeaders.SET_COOKIE, stateCookie(state, SsafyLoginStateService.TTL).toString());
		URI location = UriComponentsBuilder.fromUriString(properties.authorizationUri())
				.queryParam("client_id", properties.clientId())
				.queryParam("redirect_uri", properties.redirectUri())
				.queryParam("response_type", "code")
				.queryParam("state", state)
				.build().encode().toUri();
		return ResponseEntity.status(302).location(location).build();
	}

	@Operation(summary = "SSAFY 로그인 callback", hidden = true)
	@GetMapping("/callback")
	public ApiResponse<LoginResponse> callback(
			@RequestParam String code,
			@RequestParam String state,
			@CookieValue(name = STATE_COOKIE, required = false) String cookieState,
			HttpServletResponse response
	) {
		if (!constantTimeEquals(state, cookieState)) {
			throw new BusinessException(IdentityErrorCode.INVALID_OAUTH_STATE);
		}
		SsafyLoginState loginState = stateService.consume(state)
				.orElseThrow(() -> new BusinessException(IdentityErrorCode.INVALID_OAUTH_STATE));
		AuthenticatedExternalIdentity identity = authenticationProvider.authenticate(new SsafyAuthorizationCode(code));
		String nickname = initialNickname(loginState.nickname(), identity);
		ExternalLoginResult result = loginService.login(identity, nickname, loginState.rememberMe());
		authCookieService.write(response, result.tokens());
		response.addHeader(HttpHeaders.SET_COOKIE, stateCookie("", Duration.ZERO).toString());
		return ApiResponse.of(LoginResponse.from(result));
	}

	private String initialNickname(String requested, AuthenticatedExternalIdentity identity) {
		if (requested != null && !requested.isBlank()) {
			return requested;
		}
		if (identity.providerDisplayName() != null && identity.providerDisplayName().length() >= 2) {
			String name = identity.providerDisplayName();
			return name.length() <= 12 ? name : name.substring(0, 12);
		}
		return "사용자" + Integer.toUnsignedString(identity.providerUserId().hashCode(), 36);
	}

	private ResponseCookie stateCookie(String value, Duration maxAge) {
		return ResponseCookie.from(STATE_COOKIE, value)
				.httpOnly(true).secure(cookieProperties.secure()).sameSite(cookieProperties.sameSite())
				.path(COOKIE_PATH).maxAge(maxAge).build();
	}

	private boolean constantTimeEquals(String state, String cookieState) {
		if (state == null || cookieState == null) {
			return false;
		}
		return MessageDigest.isEqual(
				state.getBytes(StandardCharsets.UTF_8),
				cookieState.getBytes(StandardCharsets.UTF_8)
		);
	}

	private void requireConfigured() {
		if (!properties.configured()) {
			throw new IllegalStateException("SSAFY OAuth credentials are not configured");
		}
	}
}
