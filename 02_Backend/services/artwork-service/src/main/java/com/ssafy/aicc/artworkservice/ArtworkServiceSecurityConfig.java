package com.ssafy.aicc.artworkservice;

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
 * Artwork 서비스의 보안 설정(MSA 3b).
 *
 * <p>이 서비스가 맡은 경로만 연다 — Gateway 가 잘못 보내도 여기서 처리되지 않는다. 규칙은 app 의 같은 경로와
 * 같다: 갤러리·상세·다운로드·화풍·태그 조회는 공개, 업로드·분석 조회·내 작품은 로그인, AI 어휘 동기화는 관리자.
 * 작품 리포트는 아직 app 몫이라 Gateway 가 app 으로 보낸다(프롬프트 열람권·출처는 결정 #36 으로 여기서 답한다). 스튜디오 화면의 분류·출품 경로는
 * 작품을 다루는 일이라 여기서 답한다(결정 #28).
 *
 * <p>CORS 는 설정하지 않는다. 상위 설계 §5 대로 Gateway 가 단일 Origin 과 CORS 를 맡는다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CsrfProperties.class)
class ArtworkServiceSecurityConfig {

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
	SecurityFilterChain artworkSecurityFilterChain(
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
						.ignoringRequestMatchers("/internal/v1/artworks/summaries:batch-get",
								"/internal/v1/artworks/generated", "/internal/v1/identity-events",
								"/internal/v1/artworks/registrations/confirmed", "/internal/v1/admin/creator-stats",
								"/internal/v1/admin/styles/*/active", "/internal/v1/artworks/report-works:batch-get"))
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
						.requestMatchers(HttpMethod.GET, "/internal/v1/artworks/*/summary",
								"/internal/v1/artworks/styles", "/internal/v1/users/*/artwork-wallet-entries",
								"/internal/v1/admin/artwork-overview", "/internal/v1/admin/artwork-style-stats",
								"/internal/v1/users/*/artwork-profile").permitAll()
						.requestMatchers(HttpMethod.POST, "/internal/v1/artworks/summaries:batch-get",
								"/internal/v1/artworks/generated", "/internal/v1/identity-events",
								"/internal/v1/artworks/registrations/confirmed", "/internal/v1/admin/creator-stats",
								"/internal/v1/admin/styles/*/active", "/internal/v1/artworks/report-works:batch-get").permitAll()
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers("/api/admin/ai/**").hasRole("ADMIN")
						// 관리자 작품 검수(결정 #34)
						.requestMatchers("/api/admin/works", "/api/admin/works/**").hasRole("ADMIN")
						.requestMatchers("/api/users/me/works", "/api/users/me/works/*",
								"/api/users/me/works/*/hidden").authenticated()
						.requestMatchers(HttpMethod.GET,
								"/api/styles",
								"/api/tags/**",
								"/api/works",
								"/api/works/*",
								"/api/works/*/download").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/works", "/api/works/*/upload-url",
								"/api/works/*/upload-complete", "/api/works/*/analysis/retry").authenticated()
						.requestMatchers(HttpMethod.GET, "/api/works/*/analysis").authenticated()
						// 판매 프롬프트 구매 보고·작품 출처(결정 #36)
						.requestMatchers(HttpMethod.POST, "/api/works/*/prompt-unlock").authenticated()
						.requestMatchers(HttpMethod.GET, "/api/works/*/provenance").permitAll()
						// 스튜디오 화면의 작품 경로 셋(결정 #28). Gateway 가 이 셋만 여기로 보낸다
						.requestMatchers(HttpMethod.POST, "/api/studio/classify", "/api/studio/works/*/submit").authenticated()
						.requestMatchers(HttpMethod.GET, "/api/studio/works/*/classification").authenticated()
						.anyRequest().denyAll());

		return http.build();
	}
}
