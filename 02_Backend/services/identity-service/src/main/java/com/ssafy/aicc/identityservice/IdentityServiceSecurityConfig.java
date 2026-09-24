package com.ssafy.aicc.identityservice;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.common.security.AccessTokenCookieAuthenticationFilter;
import com.ssafy.aicc.common.security.AccountStatusGate;
import com.ssafy.aicc.common.security.AccessTokenVerifier;
import com.ssafy.aicc.common.security.CsrfCookieRepositories;
import com.ssafy.aicc.common.security.CsrfProperties;
import com.ssafy.aicc.common.security.RestAccessDeniedHandler;
import com.ssafy.aicc.common.security.RestAuthenticationEntryPoint;
import com.ssafy.aicc.common.security.SecurityErrorResponseWriter;
import com.ssafy.aicc.common.security.SpaCsrfTokenRequestHandler;
import com.ssafy.aicc.identity.token.TokenSubjectFactory;
import com.ssafy.aicc.identity.web.AuthCookieProperties;

/**
 * Identity 서비스의 보안 설정.
 *
 * <p>인가 규칙은 이 서비스가 맡은 경로만 연다({@code features/identity/msa-identity-service.md} §3.1).
 * 그 밖의 경로는 모두 막는다 — Gateway 가 잘못 보내도 여기서 처리되지 않는다.
 *
 * <p>CORS 는 설정하지 않는다. 상위 설계 §5 대로 Gateway 가 단일 Origin 과 CORS 를 맡는다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CsrfProperties.class)
class IdentityServiceSecurityConfig {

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

	/** 계정 상태를 요청마다 Identity 정본(자기 DB)에서 확인한다(6단계 정책 3) */
	@Bean
	AccountStatusGate accountStatusGate(org.springframework.jdbc.core.simple.JdbcClient jdbc) {
		return new com.ssafy.aicc.identity.application.IdentityAccountStatusGate(jdbc);
	}

	@Bean
	SecurityFilterChain identitySecurityFilterChain(
			HttpSecurity http,
			RestAuthenticationEntryPoint authenticationEntryPoint,
			RestAccessDeniedHandler accessDeniedHandler,
			AccessTokenVerifier accessTokenVerifier,
			AccountStatusGate accountStatusGate,
			TokenSubjectFactory tokenSubjectFactory,
			AuthCookieProperties authCookieProperties,
			CsrfProperties csrfProperties,
			Environment environment
	) throws Exception {
		// 빈이 아니라 여기서 만든다. Filter 빈은 서블릿 체인에도 자동 등록된다.
		AccessTokenCookieAuthenticationFilter accessTokenFilter = new AccessTokenCookieAuthenticationFilter(
				authCookieProperties.accessName(), accessTokenVerifier, tokenSubjectFactory, accountStatusGate);

		http
				.csrf(csrf -> csrf
						.csrfTokenRepository(CsrfCookieRepositories.create(csrfProperties))
						.csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
						// 내부 API 는 쿠키 인증이 아니다. 키는 컨트롤러가 본다
						.ignoringRequestMatchers("/internal/v1/users/*/status", "/internal/v1/users/*/sanctions",
								"/internal/v1/users/*/preferences",
								"/internal/v1/users/*/profile-image"))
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
						// 개발 로그인(LocalAuthController)은 @Profile("local") 이다. local 이 아니면 컨트롤러가 없지만 여기서도 한 번 더 막는다
						.requestMatchers("/api/auth/local/**").access((authentication, context) ->
								new AuthorizationDecision(environment.matchesProfiles("local")))
						.requestMatchers("/api/auth/**").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/users/me").authenticated()
						.requestMatchers(HttpMethod.PATCH, "/api/users/me").authenticated()
						// 지갑 연결만 여기서 한다. 같은 경로의 GET(토큰 내역)은 app 몫이라 막힌다
						.requestMatchers(HttpMethod.PATCH, "/api/users/me/wallet").authenticated()
						// 내부 API(§6.1). Gateway 가 /internal/** 을 막고, 키는 컨트롤러 메서드 안에서 본다
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*").permitAll()
						.requestMatchers(HttpMethod.POST, "/internal/v1/users/*/status").permitAll()
						// 제재 명령·보상 자격 판정(결정 #35)
						.requestMatchers(HttpMethod.POST, "/internal/v1/users/*/sanctions").permitAll()
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*/reward-eligibility").permitAll()
						// 관리자 회원 목록의 바탕 조각(결정 #37)
						.requestMatchers(HttpMethod.GET, "/internal/v1/admin/users", "/internal/v1/admin/users/*",
								"/internal/v1/users/*/profile-card").permitAll()
						// 계정 설정·사진 명령(결정 #32)
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*/preferences").permitAll()
						.requestMatchers(HttpMethod.PATCH, "/internal/v1/users/*/preferences").permitAll()
						.requestMatchers(HttpMethod.PUT, "/internal/v1/users/*/profile-image").permitAll()
						// 가입 보상 전달 감시(6단계 정책 10). 인프라 감시 Job 이 키로 읽는다
						.requestMatchers(HttpMethod.GET, "/internal/v1/ops/signup-rewards/overdue").permitAll()
						.requestMatchers("/internal/**").denyAll()
						.anyRequest().denyAll());

		return http.build();
	}

	/** app 의 SecurityConfig 와 같은 인코더다. 같은 DB 의 비밀번호 해시를 양쪽이 검증한다 */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}
}
