package com.ssafy.aicc.evaluationservice;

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
 * Evaluation 서비스의 보안 설정(MSA 4단계).
 *
 * <p>이 서비스가 맡은 경로만 연다 — 투표(`/api/play/**`), 랭킹(`/api/rankings/**`), 작품 Rating, 시즌 기록, 게임.
 * 규칙은 app 의 같은 경로와 같다: 랭킹·작품 Rating·시즌·투표 데모는 공개, `/api/rankings/me` 는 공개 목록보다 앞에서
 * 로그인을 요구하고, 나머지 투표·게임은 로그인. 그 밖은 막는다 — Gateway 가 잘못 보내도 여기서 처리되지 않는다.
 *
 * <p>CORS 는 설정하지 않는다. 상위 설계 §5 대로 Gateway 가 단일 Origin 과 CORS 를 맡는다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CsrfProperties.class)
class EvaluationServiceSecurityConfig {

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
	SecurityFilterChain evaluationSecurityFilterChain(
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
						// 내부 API 는 쿠키 인증이 아니다. 키는 컨트롤러가 본다
						.ignoringRequestMatchers("/internal/v1/artwork-events", "/internal/v1/identity-events",
								"/internal/v1/evaluation/artworks/standings:batch-get", "/internal/v1/admin/voter-stats",
								"/internal/v1/evaluation/mentor-details:batch-get"))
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
						// 내부 API. Gateway 가 /internal/** 을 막고, 키는 컨트롤러 메서드 안에서 본다
						.requestMatchers(HttpMethod.GET, "/internal/v1/evaluation/artworks/*/rating",
								"/internal/v1/evaluation/artworks/rank-eligible",
								"/internal/v1/users/*/evaluation-wallet-entries",
								// 서버 측 조립 조각(결정 #37)
								"/internal/v1/admin/evaluation-overview", "/internal/v1/admin/evaluation-style-stats",
								"/internal/v1/users/*/evaluation-profile", "/internal/v1/users/*/mentor-qualification",
								"/internal/v1/evaluation/artworks/*/report",
								// 멘토 찾기의 Evaluation 조각(6단계 정책 2)
								"/internal/v1/evaluation/mentor-candidates").permitAll()
						.requestMatchers(HttpMethod.POST, "/internal/v1/artwork-events",
								"/internal/v1/identity-events", "/internal/v1/evaluation/artworks/standings:batch-get",
								"/internal/v1/admin/voter-stats", "/internal/v1/evaluation/mentor-details:batch-get").permitAll()
						.requestMatchers("/internal/**").denyAll()
						// 공개 목록보다 앞이어야 한다. 뒤에 두면 /me 가 permitAll 에 걸려 인증 주체가 null 이 된다
						.requestMatchers(HttpMethod.GET, "/api/rankings/me").authenticated()
						.requestMatchers(HttpMethod.GET,
								"/api/works/*/rating",
								"/api/rankings/**",
								"/api/play/demo",
								"/api/seasons/**").permitAll()
						.requestMatchers("/api/play/**", "/api/game/**").authenticated()
						// 보상 청구 운영 재처리(결정 #33)
						.requestMatchers("/api/admin/rewards", "/api/admin/rewards/**").hasRole("ADMIN")
						.anyRequest().denyAll());

		return http.build();
	}
}
