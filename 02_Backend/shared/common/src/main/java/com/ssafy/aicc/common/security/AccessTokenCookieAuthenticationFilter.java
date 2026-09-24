package com.ssafy.aicc.common.security;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Access Token Cookie 로 요청을 인증한다.
 *
 * <p>토큰이 없거나 잘못됐으면 인증하지 않고 넘긴다. 막을지는 각 서비스의 인가 규칙이 정한다.
 *
 * <p><b>계정 상태를 요청마다 확인한다</b>(6단계 정책 3, {@link AccountStatusGate}). 토큰이 유효해도 계정이 정지·탈퇴됐으면 인증하지
 * 않는다 — 인증이 필요한 경로는 401 이다. Identity 를 확인할 수 없으면 인증하지 않고 {@link #ACCOUNT_STATUS_UNAVAILABLE} 표시를
 * 남긴다 — 인증 진입점이 401 대신 503 으로 답한다. 공개 경로는 원래대로 인증 없이 통과한다.
 *
 * <p><b>빈으로 등록하지 않는다.</b> Filter 빈은 Spring Boot 가 서블릿 체인에도 자동으로 건다.
 * 보안 설정에서 {@code addFilterBefore} 로 직접 넣는다.
 */
public final class AccessTokenCookieAuthenticationFilter extends OncePerRequestFilter {

	/** 요청 속성: 계정 상태를 확인하지 못했다. {@link RestAuthenticationEntryPoint} 가 503 으로 답한다 */
	public static final String ACCOUNT_STATUS_UNAVAILABLE = AccessTokenCookieAuthenticationFilter.class.getName()
			+ ".ACCOUNT_STATUS_UNAVAILABLE";

	private final String cookieName;
	private final AccessTokenVerifier verifier;
	private final AccessTokenPrincipalFactory principals;
	private final AccountStatusGate accountStatus;

	public AccessTokenCookieAuthenticationFilter(
			String cookieName,
			AccessTokenVerifier verifier,
			AccessTokenPrincipalFactory principals,
			AccountStatusGate accountStatus
	) {
		if (cookieName == null || cookieName.isBlank()) {
			throw new IllegalArgumentException("Access token cookie name is required");
		}
		this.cookieName = cookieName;
		this.verifier = Objects.requireNonNull(verifier, "verifier");
		this.principals = Objects.requireNonNull(principals, "principals");
		this.accountStatus = Objects.requireNonNull(accountStatus, "accountStatus");
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		if (SecurityContextHolder.getContext().getAuthentication() == null) {
			accessToken(request).ifPresent(token -> authenticate(token, request));
		}
		filterChain.doFilter(request, response);
	}

	private void authenticate(String accessToken, HttpServletRequest request) {
		try {
			VerifiedAccessToken token = verifier.verify(accessToken);
			try {
				if (!accountStatus.isActive(token.userId())) {
					// 정지·탈퇴·없는 계정. 토큰이 아직 유효해도 인증하지 않는다
					SecurityContextHolder.clearContext();
					return;
				}
			} catch (AccountStatusGate.AccountStatusUnavailableException unavailable) {
				request.setAttribute(ACCOUNT_STATUS_UNAVAILABLE, Boolean.TRUE);
				SecurityContextHolder.clearContext();
				return;
			}
			AuthenticatedPrincipal principal = principals.create(token);
			SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + token.role());
			SecurityContextHolder.getContext().setAuthentication(
					new UsernamePasswordAuthenticationToken(principal, null, List.of(authority)));
		} catch (InvalidAccessTokenException ignored) {
			SecurityContextHolder.clearContext();
		}
	}

	private Optional<String> accessToken(HttpServletRequest request) {
		Cookie[] cookies = request.getCookies();
		if (cookies == null) {
			return Optional.empty();
		}
		return Arrays.stream(cookies)
				.filter(cookie -> cookieName.equals(cookie.getName()))
				.map(Cookie::getValue)
				.filter(value -> !value.isBlank())
				.findFirst();
	}
}
