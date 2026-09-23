package com.ssafy.aicc.config.security;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.trace.TraceIdFilter;

@WebMvcTest(controllers = SecurityConfigTests.TestController.class)
@Import({
		SecurityConfigTests.TestController.class,
		SecurityConfig.class,
		SecurityErrorResponseWriter.class,
		RestAuthenticationEntryPoint.class,
		RestAccessDeniedHandler.class,
		TraceIdFilter.class
})
@TestPropertySource(properties = {
		"aicc.security.cors.allowed-origins=http://localhost:5173",
		"aicc.security.csrf.cookie-name=AICC_XSRF_TOKEN",
		"aicc.security.csrf.cookie-path=/",
		"aicc.security.csrf.secure=false"
})
class SecurityConfigTests {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JwtCookieAuthenticationFilter jwtCookieAuthenticationFilter;

	@BeforeEach
	void continueThroughMockedJwtFilter() throws Exception {
		doAnswer(invocation -> {
			invocation.<jakarta.servlet.FilterChain>getArgument(2).doFilter(
					invocation.getArgument(0), invocation.getArgument(1));
			return null;
		}).when(jwtCookieAuthenticationFilter).doFilter(any(), any(), any());
	}

	@Test
	void allowsPublicReadApiAndIssuesCsrfCookie() throws Exception {
		mockMvc.perform(get("/api/styles"))
				.andExpect(status().isOk())
				.andExpect(cookie().exists("AICC_XSRF_TOKEN"))
				.andExpect(header().exists(TraceIdFilter.TRACE_ID_HEADER))
				.andExpect(jsonPath("$.data").value("public"));
	}

	@Test
	void returnsCommonUnauthenticatedResponseForProtectedApi() throws Exception {
		String traceId = "security-request-123";

		mockMvc.perform(get("/api/secure")
					.header(TraceIdFilter.TRACE_ID_HEADER, traceId))
				.andExpect(status().isUnauthorized())
				.andExpect(header().string(TraceIdFilter.TRACE_ID_HEADER, traceId))
				.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
				.andExpect(jsonPath("$.traceId").value(traceId))
				.andExpect(jsonPath("$.fields").isEmpty())
				.andExpect(jsonPath("$.details").value(nullValue()));
	}

	@Test
	void returnsCommonForbiddenResponseForNonAdmin() throws Exception {
		mockMvc.perform(get("/api/admin/test")
					.with(user("member").roles("USER")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.traceId").isNotEmpty())
				.andExpect(jsonPath("$.details").value(nullValue()));
	}

	@Test
	void allowsAdminApiForAdmin() throws Exception {
		mockMvc.perform(get("/api/admin/test")
					.with(user("admin").roles("ADMIN")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").value("admin"));
	}

	@Test
	void rejectsStateChangingRequestWithoutCsrfToken() throws Exception {
		mockMvc.perform(post("/api/secure")
					.with(user("member").roles("USER")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void allowsStateChangingRequestWithCsrfToken() throws Exception {
		mockMvc.perform(post("/api/secure")
					.with(user("member").roles("USER"))
					.with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").value("changed"));
	}

	@Test
	void allowsConfiguredCorsPreflightWithCredentials() throws Exception {
		mockMvc.perform(options("/api/styles")
					.header(HttpHeaders.ORIGIN, "http://localhost:5173")
					.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.GET.name()))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
	}

	@Test
	void rejectsUnconfiguredCorsOrigin() throws Exception {
		mockMvc.perform(options("/api/styles")
					.header(HttpHeaders.ORIGIN, "https://attacker.example")
					.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, HttpMethod.GET.name()))
				.andExpect(status().isForbidden())
				.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	@Test
	void deniesInternalApiEvenForAdminUntilInternalAuthenticationExists() throws Exception {
		mockMvc.perform(get("/internal/test")
					.with(user("admin").roles("ADMIN")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@RestController
	public static class TestController {

		@GetMapping("/api/styles")
		ApiResponse<String> publicApi() {
			return ApiResponse.of("public");
		}

		@GetMapping("/api/secure")
		ApiResponse<String> secureApi(@AuthenticationPrincipal Object principal) {
			return ApiResponse.of(principal.toString());
		}

		@PostMapping("/api/secure")
		ApiResponse<String> change() {
			return ApiResponse.of("changed");
		}

		@GetMapping("/api/admin/test")
		ApiResponse<String> adminApi() {
			return ApiResponse.of("admin");
		}

		@GetMapping("/internal/test")
		ApiResponse<String> internalApi() {
			return ApiResponse.of("internal");
		}
	}
}
