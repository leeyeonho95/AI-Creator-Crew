package com.ssafy.aicc.config.security;

import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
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
import com.ssafy.aicc.common.trace.TraceIdFilter;
import com.ssafy.aicc.identity.token.TokenSubjectFactory;
import com.ssafy.aicc.identity.web.AuthCookieProperties;

// OAuth 제공자 설정은 Identity 모듈의 IdentityWebConfiguration 이 연다. 인증 Cookie 설정은
// 여기서도 연다 — 필터가 Cookie 이름을 쓰고, 같은 설정을 두 곳에서 열어도 빈은 하나만 생긴다.
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
		CorsProperties.class,
		CsrfProperties.class,
		AuthCookieProperties.class,
		LocalAuthProperties.class
})
public class SecurityConfig {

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
	 * 계정 상태를 요청마다 Identity 정본에서 확인한다(6단계 정책 3). app 단독이면 같은 DB 의 {@code identity.users} 를 보고, MSA
	 * 스택({@code aicc.identity.remote.enabled})이면 Identity 내부 API 로 묻는다 — app 전용 계정은 identity schema 를 읽지 못한다.
	 */
	@Bean
	AccountStatusGate accountStatusGate(
			org.springframework.jdbc.core.simple.JdbcClient jdbc,
			@org.springframework.beans.factory.annotation.Value("${aicc.identity.remote.enabled:false}") boolean remote,
			@org.springframework.beans.factory.annotation.Value("${aicc.identity.remote.base-url:}") String identityBaseUrl,
			@org.springframework.beans.factory.annotation.Value("${aicc.identity.remote.internal-key:}") String internalKey,
			@org.springframework.beans.factory.annotation.Value("${aicc.identity.remote.connect-timeout:1s}") java.time.Duration connectTimeout,
			@org.springframework.beans.factory.annotation.Value("${aicc.identity.remote.read-timeout:2s}") java.time.Duration readTimeout
	) {
		return remote
				? new com.ssafy.aicc.common.security.RemoteAccountStatusGate(identityBaseUrl, internalKey, connectTimeout, readTimeout)
				: new com.ssafy.aicc.identity.application.IdentityAccountStatusGate(jdbc);
	}

	@Bean
	SecurityFilterChain securityFilterChain(
			HttpSecurity http,
			RestAuthenticationEntryPoint authenticationEntryPoint,
			RestAccessDeniedHandler accessDeniedHandler,
			AccessTokenVerifier accessTokenVerifier,
			AccountStatusGate accountStatusGate,
			TokenSubjectFactory tokenSubjectFactory,
			AuthCookieProperties authCookieProperties,
			CsrfProperties csrfProperties
	) throws Exception {
		// 빈이 아니라 여기서 만든다. Filter 빈은 서블릿 체인에도 자동 등록된다.
		AccessTokenCookieAuthenticationFilter accessTokenFilter = new AccessTokenCookieAuthenticationFilter(
				authCookieProperties.accessName(), accessTokenVerifier, tokenSubjectFactory, accountStatusGate);

		http
				.cors(Customizer.withDefaults())
				.csrf(csrf -> csrf
					.csrfTokenRepository(CsrfCookieRepositories.create(csrfProperties))
					.csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
					.ignoringRequestMatchers("/internal/v1/artworks/registrations/confirmed", "/internal/v1/users/*/status",
							"/internal/v1/identity-events", "/internal/v1/artworks/summaries:batch-get",
							"/internal/v1/artworks/generated", "/internal/v1/evaluation/artworks/standings:batch-get",
							"/internal/v1/users/*/preferences", "/internal/v1/users/*/profile-image",
							"/internal/v1/users/*/sanctions", "/internal/v1/admin/creator-stats",
							"/internal/v1/admin/voter-stats", "/internal/v1/admin/styles/*/active",
							"/internal/v1/artworks/report-works:batch-get", "/internal/v1/evaluation/mentor-details:batch-get",
							"/internal/v1/users/*/mentor-settings"))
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
						.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
						// 모두 @Profile("local") 컨트롤러다. 배포 스택은 prod 프로필로 뜨므로
						// 서버에는 핸들러 자체가 없고 이 규칙에 걸릴 요청도 없다.
						.requestMatchers("/dev/assets/**", "/dev/auth-test", "/dev/blockchain-test",
								"/dev/play-test", "/dev/studio/**").permitAll()
						.requestMatchers("/actuator/health", "/actuator/health/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
						// The dedicated internal-key filter authenticates this exact route before MVC.
						.requestMatchers(HttpMethod.POST,
								"/internal/v1/artworks/registrations/confirmed").permitAll()
						// The controller verifies X-Internal-Api-Key before reading sanction data.
						.requestMatchers(HttpMethod.GET,
								"/internal/v1/users/*/reward-eligibility").permitAll()
						// The controller authenticates this transitional Evaluation read endpoint.
						.requestMatchers(HttpMethod.GET,
								"/internal/v1/users/*/evaluation-wallet-entries").permitAll()
						// 서버 측 조립 조각(결정 #37). 컨트롤러가 키를 보고, 조각 API 를 켜지 않은 app 에는 핸들러가 없어 404 다
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*/studio-wallet-entries",
								"/internal/v1/users/*/artwork-wallet-entries", "/internal/v1/users/*/profile-card",
								"/internal/v1/users/*/evaluation-profile", "/internal/v1/users/*/mentor-qualification",
								"/internal/v1/users/*/artwork-profile", "/internal/v1/admin/users",
								"/internal/v1/admin/users/*", "/internal/v1/admin/artwork-overview",
								"/internal/v1/admin/artwork-style-stats", "/internal/v1/admin/evaluation-overview",
								"/internal/v1/admin/evaluation-style-stats", "/internal/v1/admin/studio-overview",
								// Mentoring·멘토 찾기 조각(6단계 정책 2)
								"/internal/v1/users/*/mentoring-profile", "/internal/v1/users/*/mentoring-wallet-entries",
								"/internal/v1/evaluation/mentor-candidates").permitAll()
						.requestMatchers(HttpMethod.PATCH, "/internal/v1/users/*/mentor-settings").permitAll()
						// 가입 보상 전달 감시(6단계 정책 10). Identity 내부 API 를 켠 실행 파일만 핸들러가 있다
						.requestMatchers(HttpMethod.GET, "/internal/v1/ops/signup-rewards/overdue").permitAll()
						.requestMatchers(HttpMethod.POST, "/internal/v1/admin/creator-stats", "/internal/v1/admin/voter-stats",
								"/internal/v1/admin/styles/*/active", "/internal/v1/artworks/report-works:batch-get",
								"/internal/v1/evaluation/mentor-details:batch-get").permitAll()
						.requestMatchers(HttpMethod.GET, "/internal/v1/evaluation/artworks/*/report").permitAll()
						// Identity 내부 API. 컨트롤러가 키를 보고, aicc.identity.internal-api.enabled 가 꺼진 app 에는
						// 핸들러가 없어 404 다(identity-service 가 정본).
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*").permitAll()
						.requestMatchers(HttpMethod.POST, "/internal/v1/users/*/status").permitAll()
						// Identity 제재 명령(결정 #35). app 은 Identity 내부 API 를 끄고 켜면 키로 본다
						.requestMatchers(HttpMethod.POST, "/internal/v1/users/*/sanctions").permitAll()
						// Identity 계정 설정·사진 명령(결정 #32). app 은 이 컨트롤러를 끄고(identity-service 가 답한다) 켜면 키로 본다
						.requestMatchers(HttpMethod.GET, "/internal/v1/users/*/preferences").permitAll()
						.requestMatchers(HttpMethod.PATCH, "/internal/v1/users/*/preferences").permitAll()
						.requestMatchers(HttpMethod.PUT, "/internal/v1/users/*/profile-image").permitAll()
						// Identity 이벤트 수신부(사용자 읽기 모델). 컨트롤러가 키를 본다
						.requestMatchers(HttpMethod.POST, "/internal/v1/identity-events").permitAll()
						// Artwork 내부 API(요약·생성물 등록, MSA 3a). 컨트롤러가 키를 본다
						.requestMatchers(HttpMethod.GET, "/internal/v1/artworks/*/summary",
								"/internal/v1/artworks/styles").permitAll()
						// artwork-service 가 읽어 가는 Evaluation 값·열람권(MSA 3b). 컨트롤러가 키를 본다
						.requestMatchers(HttpMethod.GET, "/internal/v1/evaluation/artworks/*/rating",
								"/internal/v1/evaluation/artworks/rank-eligible",
								"/internal/v1/prompt-unlocks/*/buyers/*").permitAll()
						.requestMatchers(HttpMethod.POST, "/internal/v1/artworks/summaries:batch-get",
								"/internal/v1/artworks/generated", "/internal/v1/evaluation/artworks/standings:batch-get").permitAll()
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers("/api/admin/**").hasRole("ADMIN")
						.requestMatchers("/api/auth/**").permitAll()
						// /api/rankings/** 공개 목록보다 앞이어야 한다. 뒤에 두면 /me가 먼저 permitAll에
						// 걸려 인증 주체가 null이 되고 500으로 새어 나간다.
						.requestMatchers(HttpMethod.GET, "/api/rankings/me").authenticated()
						// 같은 이유로 /api/users/* 공개보다 앞이다. 순서가 뒤집히면 /api/users/me 와
						// 그 아래(프로필·설정·지갑·내 작품)가 통째로 비로그인에 열린다.
						.requestMatchers("/api/users/me", "/api/users/me/**").authenticated()
						.requestMatchers(HttpMethod.GET,
								"/api/system/status",
								"/api/styles",
								"/api/tags/**",
								"/api/topics/**",
								"/api/works",
								"/api/works/*",
								"/api/works/*/download",
								"/api/works/*/provenance",
								"/api/works/*/rating",
								"/api/rankings/**",
								// 공개 프로필(SC-25). 발주자나 채용 담당이 링크로 받아 보는 자리라
								// 로그인 없이 열린다. 본인이 공개를 꺼두면 서비스가 404 로 답한다.
								"/api/users/*",
								"/api/play/demo",
								"/api/seasons/**"
						).permitAll()
						.requestMatchers("/api/**").authenticated()
						.anyRequest().denyAll());

		return http.build();
	}

	/**
	 * 자체 가입(provider = LOCAL)의 비밀번호 해시.
	 *
	 * <p>{@code {bcrypt}} 처럼 알고리즘 접두어가 붙어 저장된다. 나중에 알고리즘을 바꿔도
	 * 옛 해시를 그대로 검증할 수 있다 - {@code auth_identities.password_hash} 를
	 * varchar(100) 으로 잡아둔 이유다(BCrypt 자체는 60자).
	 *
	 * <p>OAuth 로그인은 이 빈을 쓰지 않는다.
	 */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	@Bean
	CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(properties.allowedOrigins());
		configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		configuration.setAllowedHeaders(List.of(
				HttpHeaders.ACCEPT,
				HttpHeaders.CONTENT_TYPE,
				CsrfCookieRepositories.HEADER_NAME,
				TraceIdFilter.TRACE_ID_HEADER
		));
		configuration.setExposedHeaders(List.of(
				TraceIdFilter.TRACE_ID_HEADER,
				HttpHeaders.LOCATION,
				HttpHeaders.RETRY_AFTER
		));
		configuration.setAllowCredentials(true);
		configuration.setMaxAge(3600L);

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}
}
