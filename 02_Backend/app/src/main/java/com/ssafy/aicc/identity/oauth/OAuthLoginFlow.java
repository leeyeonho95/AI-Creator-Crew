package com.ssafy.aicc.identity.oauth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.ErrorCode;
import com.ssafy.aicc.config.security.AuthCookieProperties;
import com.ssafy.aicc.config.security.AuthCookieService;
import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.application.ExternalLoginResult;
import com.ssafy.aicc.identity.application.ExternalLoginService;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.application.NicknameService;

import jakarta.servlet.http.HttpServletResponse;

@Component
public class OAuthLoginFlow {

	private static final Logger log = LoggerFactory.getLogger(OAuthLoginFlow.class);

	private final OAuthLoginStateService stateService;
	private final ExternalLoginService loginService;
	private final AuthCookieService authCookieService;
	private final AuthCookieProperties cookieProperties;
	private final NicknameService nicknameService;

	public OAuthLoginFlow(
			OAuthLoginStateService stateService,
			ExternalLoginService loginService,
			AuthCookieService authCookieService,
			AuthCookieProperties cookieProperties,
			NicknameService nicknameService
	) {
		this.stateService = stateService;
		this.loginService = loginService;
		this.authCookieService = authCookieService;
		this.cookieProperties = cookieProperties;
		this.nicknameService = nicknameService;
	}

	public String begin(
			AuthProvider provider,
			String nickname,
			boolean rememberMe,
			String stateCookieName,
			String cookiePath,
			HttpServletResponse response
	) {
		String state = stateService.create(provider, nickname, rememberMe);
		response.addHeader(HttpHeaders.SET_COOKIE,
				stateCookie(stateCookieName, cookiePath, state, OAuthLoginStateService.TTL).toString());
		log.debug("{} OAuth login started: flow={}, rememberMe={}, nicknameProvided={}",
				provider, flowId(state), rememberMe, nickname != null && !nickname.isBlank());
		return state;
	}

	public ResponseEntity<Void> callback(
			AuthProvider provider,
			String code,
			String state,
			String error,
			String errorDescription,
			String cookieState,
			String stateCookieName,
			String cookiePath,
			String successUri,
			String failureUri,
			ErrorCode authenticationFailure,
			Function<String, AuthenticatedExternalIdentity> authenticate,
			HttpServletResponse response
	) {
		String flow = flowId(state);
		boolean stateMatches = constantTimeEquals(state, cookieState);
		log.debug("{} OAuth callback received: flow={}, statePresent={}, cookieStatePresent={}, stateMatches={}, codePresent={}, codeLength={}, providerError={}",
				provider, flow, state != null, cookieState != null, stateMatches, code != null && !code.isBlank(),
				code == null ? 0 : code.length(), safeProviderError(error));

		try {
			if (!stateMatches) {
				throw new BusinessException(IdentityErrorCode.INVALID_OAUTH_STATE);
			}
			OAuthLoginState loginState = stateService.consume(provider, state)
					.orElseThrow(() -> new BusinessException(IdentityErrorCode.INVALID_OAUTH_STATE));
			if (error != null || code == null || code.isBlank()) {
				log.debug("{} OAuth provider rejected login: flow={}, error={}, descriptionPresent={}",
						provider, flow, safeProviderError(error), errorDescription != null && !errorDescription.isBlank());
				throw new BusinessException(authenticationFailure);
			}

			AuthenticatedExternalIdentity identity = authenticate.apply(code);
			ExternalLoginResult result = loginService.login(
					identity, initialNickname(loginState.nickname(), identity), loginState.rememberMe());
			authCookieService.write(response, result.tokens());
			log.debug("{} OAuth login succeeded: flow={}, newlyCreated={}, providerUserIdPresent={}",
					provider, flow, result.identity().newlyCreated(), identity.providerUserId() != null);
			return redirect(response, successUri, "success", null, provider, stateCookieName, cookiePath);
		} catch (BusinessException exception) {
			log.debug("{} OAuth login failed: flow={}, reason={}", provider, flow, exception.errorCode().code());
			return redirect(response, failureUri, "failure", exception.errorCode().code(), provider, stateCookieName, cookiePath);
		}
	}

	private String initialNickname(String requested, AuthenticatedExternalIdentity identity) {
		if (requested != null && !requested.isBlank()) {
			return requested;
		}
		if (identity.providerDisplayName() != null && identity.providerDisplayName().length() >= 2) {
			String name = identity.providerDisplayName();
			String candidate = name.length() <= 12 ? name : name.substring(0, 12);
			if (nicknameService.isAvailable(candidate)) {
				return candidate;
			}
		}
		return "사용자" + Integer.toUnsignedString(
				(identity.provider().name() + ":" + identity.providerUserId()).hashCode(), 36);
	}

	private ResponseEntity<Void> redirect(
			HttpServletResponse response,
			String target,
			String result,
			String reason,
			AuthProvider provider,
			String stateCookieName,
			String cookiePath
	) {
		response.addHeader(HttpHeaders.SET_COOKIE,
				stateCookie(stateCookieName, cookiePath, "", Duration.ZERO).toString());
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setHeader("Referrer-Policy", "no-referrer");
		UriComponentsBuilder location = UriComponentsBuilder.fromUriString(target).queryParam("result", result);
		if (reason != null) {
			location.queryParam("reason", reason);
		}
		URI uri = location.queryParam("provider", provider.name().toLowerCase()).build().encode().toUri();
		return ResponseEntity.status(302).location(uri).build();
	}

	private ResponseCookie stateCookie(String name, String path, String value, Duration maxAge) {
		return ResponseCookie.from(name, value)
				.httpOnly(true).secure(cookieProperties.secure()).sameSite(cookieProperties.sameSite())
				.path(path).maxAge(maxAge).build();
	}

	private boolean constantTimeEquals(String state, String cookieState) {
		if (state == null || cookieState == null) {
			return false;
		}
		return MessageDigest.isEqual(
				state.getBytes(StandardCharsets.UTF_8), cookieState.getBytes(StandardCharsets.UTF_8));
	}

	private String flowId(String state) {
		if (state == null || state.isBlank()) {
			return "missing";
		}
		return state.substring(0, Math.min(8, state.length()));
	}

	private String safeProviderError(String error) {
		if (error == null || error.isBlank()) {
			return "none";
		}
		String safe = error.replaceAll("[^A-Za-z0-9_.-]", "_");
		return safe.substring(0, Math.min(64, safe.length()));
	}

}
