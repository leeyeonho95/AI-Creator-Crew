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
 * <p><b>빈으로 등록하지 않는다.</b> Filter 빈은 Spring Boot 가 서블릿 체인에도 자동으로 건다.
 * 보안 설정에서 {@code addFilterBefore} 로 직접 넣는다.
 */
public final class AccessTokenCookieAuthenticationFilter extends OncePerRequestFilter {

	private final String cookieName;
	private final AccessTokenVerifier verifier;
	private final AccessTokenPrincipalFactory principals;

	public AccessTokenCookieAuthenticationFilter(
			String cookieName,
			AccessTokenVerifier verifier,
			AccessTokenPrincipalFactory principals
	) {
		if (cookieName == null || cookieName.isBlank()) {
			throw new IllegalArgumentException("Access token cookie name is required");
		}
		this.cookieName = cookieName;
		this.verifier = Objects.requireNonNull(verifier, "verifier");
		this.principals = Objects.requireNonNull(principals, "principals");
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		if (SecurityContextHolder.getContext().getAuthentication() == null) {
			accessToken(request).ifPresent(this::authenticate);
		}
		filterChain.doFilter(request, response);
	}

	private void authenticate(String accessToken) {
		try {
			VerifiedAccessToken token = verifier.verify(accessToken);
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
