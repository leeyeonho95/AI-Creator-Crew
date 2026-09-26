package com.ssafy.aicc.mentoringservice;

import java.time.Duration;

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
import com.ssafy.aicc.common.security.AccessTokenPrincipalFactory;
import com.ssafy.aicc.common.security.AccessTokenVerifier;
import com.ssafy.aicc.common.security.AccountStatusGate;
import com.ssafy.aicc.common.security.CsrfCookieRepositories;
import com.ssafy.aicc.common.security.CsrfProperties;
import com.ssafy.aicc.common.security.RemoteAccountStatusGate;
import com.ssafy.aicc.common.security.RestAccessDeniedHandler;
import com.ssafy.aicc.common.security.RestAuthenticationEntryPoint;
import com.ssafy.aicc.common.security.SecurityErrorResponseWriter;
import com.ssafy.aicc.common.security.SpaCsrfTokenRequestHandler;

/**
 * Mentoring 서비스의 보안 설정(6단계 정책 2).
 *
 * <p>이 서비스가 맡은 경로만 연다 — 멘토 찾기·멘토 프로필, 멘토링 요청·요청함·대화·수락/거절·답변·평가·공개 동의. 모두 로그인이
 * 필요하다(app 의 {@code /api/**} 규칙과 같다). 지급·반환 실패 운영 재처리({@code /api/admin/mentorings/**})는 ADMIN 만. 받는 내부 API 는 Identity 이벤트 수신, 내 프로필·내 설정·토큰 내역의 Mentoring 조각이다.
 *
 * <p>CORS 는 설정하지 않는다. Gateway 가 단일 Origin 과 CORS 를 맡는다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CsrfProperties.class)
class MentoringServiceSecurityConfig {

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
			@Value("${aicc.security.account-status.identity-base-url}") String identityBaseUrl,
			@Value("${aicc.security.account-status.internal-key}") String internalKey,
			@Value("${aicc.security.account-status.connect-timeout:1s}") Duration connectTimeout,
			@Value("${aicc.security.account-status.read-timeout:2s}") Duration readTimeout
	) {
		return new RemoteAccountStatusGate(identityBaseUrl, internalKey, connectTimeout, readTimeout);
	}

	@Bean
	SecurityFilterChain mentoringSecurityFilterChain(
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
						.csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
						// 내부 API 는 쿠키가 아니라 키로 부른다. 키는 컨트롤러 메서드 안에서 본다
						.ignoringRequestMatchers("/internal/v1/identity-events", "/internal/v1/users/*/mentor-settings"))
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
						// 내부 API. 키는 컨트롤러 메서드 안에서 본다
						.requestMatchers(HttpMethod.POST, "/internal/v1/identity-events").permitAll()
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*/mentoring-profile",
								"/internal/v1/users/*/mentoring-wallet-entries").permitAll()
						.requestMatchers(HttpMethod.PATCH, "/internal/v1/users/*/mentor-settings").permitAll()
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers(HttpMethod.GET, "/api/mentors", "/api/mentors/*", "/api/mentorings/mine",
								"/api/mentorings/inbox", "/api/mentorings/*").authenticated()
						.requestMatchers(HttpMethod.POST, "/api/mentorings", "/api/mentorings/*/respond",
								"/api/mentorings/*/answer", "/api/mentorings/*/rate", "/api/mentorings/*/archive")
						.authenticated()
						// 지급·반환 실패 운영 재처리(6단계 정책 9)
						.requestMatchers("/api/admin/mentorings", "/api/admin/mentorings/**").hasRole("ADMIN")
						.anyRequest().denyAll());

		return http.build();
	}
}
