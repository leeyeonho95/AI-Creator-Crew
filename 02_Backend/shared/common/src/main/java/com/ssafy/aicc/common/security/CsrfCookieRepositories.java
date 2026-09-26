package com.ssafy.aicc.common.security;

import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/**
 * CSRF Double Submit Cookie 저장소. 모든 서비스가 같은 Cookie·Header 이름으로 검증해야
 * 프론트가 서비스를 구분하지 않고 같은 토큰을 보낼 수 있다.
 */
public final class CsrfCookieRepositories {

	public static final String HEADER_NAME = "X-XSRF-TOKEN";

	private CsrfCookieRepositories() {
	}

	public static CookieCsrfTokenRepository create(CsrfProperties properties) {
		CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
		repository.setCookieName(properties.cookieName());
		repository.setHeaderName(HEADER_NAME);
		repository.setCookieCustomizer(cookie -> cookie
				.path(properties.cookiePath())
				.secure(properties.secure())
				.sameSite("Lax"));
		return repository;
	}
}
