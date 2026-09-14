package com.ssafy.aicc.identity.ssafy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.error.IdentityErrorCode;

class SsafyAuthenticationProviderTests {

	private static final String TOKEN_URI = "https://ssafy.test/token";
	private static final String USER_URI = "https://ssafy.test/userInfo";
	private MockRestServiceServer server;
	private SsafyAuthenticationProvider provider;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		provider = new SsafyAuthenticationProvider(builder, new SsafyOAuthProperties(
				"client-id", "client-secret", "http://localhost/callback",
				"http://localhost/success", "http://localhost/failure",
				"https://ssafy.test/authorize", TOKEN_URI, USER_URI));
	}

	@Test
	void exchangesCodeAndReturnsOnlyNormalizedIdentity() {
		server.expect(requestTo(TOKEN_URI))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
				.andExpect(content().string(org.hamcrest.Matchers.allOf(
						org.hamcrest.Matchers.containsString("grant_type=authorization_code"),
						org.hamcrest.Matchers.containsString("client_id=client-id"),
						org.hamcrest.Matchers.containsString("client_secret=client-secret"),
						org.hamcrest.Matchers.containsString("code=authorization-code"))))
				.andRespond(withSuccess("""
						{"token_type":"bearer","access_token":"ssafy-access","expires_in":"3600",
						 "refresh_token":"unused","refresh_token_expires_in":86400}
						""", MediaType.APPLICATION_JSON));
		server.expect(requestTo(USER_URI))
				.andExpect(header("Authorization", "Bearer ssafy-access"))
				.andRespond(withSuccess("""
						{"userId":" ssafy-user-1 ","email":"user@ssafy.com","name":"사용자 이름"}
						""", MediaType.APPLICATION_JSON));

		AuthenticatedExternalIdentity result = provider.authenticate(new SsafyAuthorizationCode("authorization-code"));

		assertThat(result.provider()).isEqualTo(AuthProvider.SSAFY);
		assertThat(result.providerUserId()).isEqualTo("ssafy-user-1");
		assertThat(result.providerEmail()).isEqualTo("user@ssafy.com");
		assertThat(result.providerDisplayName()).isEqualTo("사용자 이름");
		server.verify();
	}

	@Test
	void mapsRejectedAuthorizationCodeToStableAuthenticationError() {
		server.expect(requestTo(TOKEN_URI)).andRespond(withUnauthorizedRequest());

		assertThatThrownBy(() -> provider.authenticate(new SsafyAuthorizationCode("invalid")))
				.isInstanceOfSatisfying(BusinessException.class, exception ->
						assertThat(exception.errorCode()).isEqualTo(IdentityErrorCode.SSAFY_AUTHENTICATION_FAILED));
	}
}
