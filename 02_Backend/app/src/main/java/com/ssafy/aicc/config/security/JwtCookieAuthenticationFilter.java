package com.ssafy.aicc.config.security;

import java.io.IOException;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ssafy.aicc.identity.token.InvalidAuthTokenException;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtCookieAuthenticationFilter extends OncePerRequestFilter {

	private final AuthCookieService cookieService;
	private final JwtAuthTokenService tokenService;

	public JwtCookieAuthenticationFilter(AuthCookieService cookieService, JwtAuthTokenService tokenService) {
		this.cookieService = cookieService;
		this.tokenService = tokenService;
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		if (SecurityContextHolder.getContext().getAuthentication() == null) {
			cookieService.accessToken(request).ifPresent(this::authenticate);
		}
		filterChain.doFilter(request, response);
	}

	private void authenticate(String accessToken) {
		try {
			TokenSubject subject = tokenService.parseAccessToken(accessToken);
			SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + subject.role().name());
			SecurityContextHolder.getContext().setAuthentication(
					new UsernamePasswordAuthenticationToken(subject, null, List.of(authority)));
		} catch (InvalidAuthTokenException ignored) {
			SecurityContextHolder.clearContext();
		}
	}
}
