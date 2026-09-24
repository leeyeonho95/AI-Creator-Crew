package com.ssafy.aicc.studioservice;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.security.AccessTokenCookieAuthenticationFilter;
import com.ssafy.aicc.common.security.AccountStatusGate;
import com.ssafy.aicc.common.security.AccessTokenPrincipalFactory;
import com.ssafy.aicc.common.security.AccessTokenVerifier;
import com.ssafy.aicc.common.security.CsrfCookieRepositories;
import com.ssafy.aicc.common.security.CsrfProperties;
import com.ssafy.aicc.common.security.RestAccessDeniedHandler;
import com.ssafy.aicc.common.security.RestAuthenticationEntryPoint;
import com.ssafy.aicc.common.security.SecurityErrorResponseWriter;
import com.ssafy.aicc.common.security.SpaCsrfTokenRequestHandler;

/**
 * Studio 서비스의 보안 설정(MSA 5단계).
 *
 * <p>이 서비스가 맡은 경로만 연다 — 생성 모델·생성 요청·진행 폴링·만든 그림 목록·소각 정산, 코칭, 토큰 잔액. 모두
 * 로그인이 필요하다(app 의 {@code /api/**} 규칙과 같다). 출품 전 분류·생성물 분류·출품은 Artwork 가 답하고(결정 #28)
 * Gateway 가 artwork-service 로 보낸다. 받는 내부 API 는 토큰 내역의 Studio 몫 하나다.
 *
 * <p>CORS 는 설정하지 않는다. 상위 설계 §5 대로 Gateway 가 단일 Origin 과 CORS 를 맡는다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CsrfProperties.class)
class StudioServiceSecurityConfig {

	@Bean
	SecurityErrorResponseWriter securityErrorResponseWriter(ObjectMapper objectMapper) {
		return new SecurityErrorResponseWriter(objectMapper);
	}

	@Bean
	RestAuthenticationEntryPoint restAuthenticationEntryPoint(SecurityErrorResponseWriter responseWriter) {
		return new RestAuthenticationEntryPoint(responseWriter);
	}

	@Bean
	RestAccessDeniedHandler restAccessDeniedHandler(SecurityErrorResponseWriter responseWriter) {
		return new RestAccessDeniedHandler(responseWriter);
	}

	/**
	 * 계정 상태를 요청마다 Identity 정본에서 확인한다(6단계 정책 3). 정지·탈퇴 계정은 기존 토큰으로도 통과하지 못하고, Identity 를
	 * 확인할 수 없으면 인증이 필요한 요청은 503 이다. 캐시하지 않는다.
	 */
	@Bean
	AccountStatusGate accountStatusGate(
			@org.springframework.beans.factory.annotation.Value("${aicc.security.account-status.identity-base-url}") String identityBaseUrl,
			@org.springframework.beans.factory.annotation.Value("${aicc.security.account-status.internal-key}") String internalKey,
			@org.springframework.beans.factory.annotation.Value("${aicc.security.account-status.connect-timeout:1s}") java.time.Duration connectTimeout,
			@org.springframework.beans.factory.annotation.Value("${aicc.security.account-status.read-timeout:2s}") java.time.Duration readTimeout
	) {
		return new com.ssafy.aicc.common.security.RemoteAccountStatusGate(identityBaseUrl, internalKey, connectTimeout, readTimeout);
	}

	@Bean
	SecurityFilterChain studioSecurityFilterChain(
			HttpSecurity http,
			RestAuthenticationEntryPoint authenticationEntryPoint,
			RestAccessDeniedHandler accessDeniedHandler,
			AccessTokenVerifier accessTokenVerifier,
			AccountStatusGate accountStatusGate,
			CsrfProperties csrfProperties,
			@Value("${aicc.security.cookie.access-name:AICC_ACCESS_TOKEN}") String accessCookieName
	) throws Exception {
		// 빈이 아니라 여기서 만든다. Filter 빈은 서블릿 체인에도 자동 등록된다.
		AccessTokenCookieAuthenticationFilter accessTokenFilter = new AccessTokenCookieAuthenticationFilter(
				accessCookieName, accessTokenVerifier, AccessTokenPrincipalFactory.standard(), accountStatusGate);

		http
				.csrf(csrf -> csrf
						.csrfTokenRepository(CsrfCookieRepositories.create(csrfProperties))
						.csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
				.sessionManagement(session -> session
						.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.requestCache(cache -> cache.disable())
				.formLogin(form -> form.disable())
				.httpBasic(basic -> basic.disable())
				.logout(logout -> logout.disable())
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.addFilterBefore(accessTokenFilter, UsernamePasswordAuthenticationFilter.class)
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						// 토큰 내역의 Studio 몫. 키는 컨트롤러 메서드 안에서 본다
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*/studio-wallet-entries",
								"/internal/v1/admin/studio-overview").permitAll()
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers(HttpMethod.GET, "/api/studio/models", "/api/studio/creations",
								"/api/studio/jobs/*", "/api/tokens/balance", "/api/coach/taxonomy").authenticated()
						.requestMatchers(HttpMethod.POST, "/api/studio/generate", "/api/studio/jobs/*/settle",
								"/api/coach/*").authenticated()
						.anyRequest().denyAll());

		return http.build();
	}
}
