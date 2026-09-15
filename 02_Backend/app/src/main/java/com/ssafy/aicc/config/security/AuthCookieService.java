package com.ssafy.aicc.config.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.token.IssuedTokenPair;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class AuthCookieService {

	private final AuthCookieProperties properties;
	private final Clock clock;

	public AuthCookieService(AuthCookieProperties properties, Clock clock) {
		this.properties = properties;
		this.clock = clock;
	}

	public Optional<String> accessToken(HttpServletRequest request) {
		return cookie(request, properties.accessName());
	}

	public Optional<String> refreshToken(HttpServletRequest request) {
		return cookie(request, properties.refreshName());
	}

	public void write(HttpServletResponse response, IssuedTokenPair tokens) {
		add(response, properties.accessName(), tokens.accessToken(), properties.accessPath(), tokens.accessExpiresAt());
		add(response, properties.refreshName(), tokens.refreshToken(), properties.refreshPath(), tokens.refreshExpiresAt());
	}

	public void clear(HttpServletResponse response) {
		addExpired(response, properties.accessName(), properties.accessPath());
		addExpired(response, properties.refreshName(), properties.refreshPath());
	}

	private Optional<String> cookie(HttpServletRequest request, String name) {
		Cookie[] cookies = request.getCookies();
		if (cookies == null) {
			return Optional.empty();
		}
		return Arrays.stream(cookies)
				.filter(cookie -> name.equals(cookie.getName()))
				.map(Cookie::getValue)
				.filter(value -> !value.isBlank())
				.findFirst();
	}

	private void add(HttpServletResponse response, String name, String value, String path, Instant expiresAt) {
		long maxAgeSeconds = Math.max(0, Duration.between(clock.instant(), expiresAt).toSeconds());
		ResponseCookie cookie = base(name, value, path)
				.maxAge(Duration.ofSeconds(maxAgeSeconds))
				.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}

	private void addExpired(HttpServletResponse response, String name, String path) {
		ResponseCookie cookie = base(name, "", path)
				.maxAge(Duration.ZERO)
				.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}

	private ResponseCookie.ResponseCookieBuilder base(String name, String value, String path) {
		return ResponseCookie.from(name, value)
				.httpOnly(true)
				.secure(properties.secure())
				.sameSite(properties.sameSite())
				.path(path);
	}
}
