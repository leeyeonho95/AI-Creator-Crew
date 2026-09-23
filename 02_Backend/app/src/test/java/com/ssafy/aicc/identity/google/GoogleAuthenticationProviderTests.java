package com.ssafy.aicc.identity.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.domain.AuthProvider;

class GoogleAuthenticationProviderTests {

	private static final String TOKEN_URI = "https://google.test/token";
	private static final String USER_URI = "https://google.test/userinfo";
	private MockRestServiceServer server;
	private GoogleAuthenticationProvider provider;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		provider = new GoogleAuthenticationProvider(builder, new GoogleOAuthProperties(
				"client-id", "client-secret", "http://localhost/callback",
				"http://localhost/success", "http://localhost/failure",
				"https://google.test/authorize", TOKEN_URI, USER_URI));
	}

	@Test
	void exchangesCodeAndMapsGoogleUserInfo() {
		server.expect(requestTo(TOKEN_URI))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
				.andExpect(content().string(org.hamcrest.Matchers.allOf(
						org.hamcrest.Matchers.containsString("client_id=client-id"),
						org.hamcrest.Matchers.containsString("client_secret=client-secret"),
						org.hamcrest.Matchers.containsString("code=authorization-code"))))
				.andRespond(withSuccess("{\"access_token\":\"google-access\"}", MediaType.APPLICATION_JSON));
		server.expect(requestTo(USER_URI))
				.andExpect(header("Authorization", "Bearer google-access"))
				.andRespond(withSuccess(
						"{\"sub\":\"google-user\",\"email\":\"user@gmail.com\",\"name\":\"Google User\"}",
						MediaType.APPLICATION_JSON));

		AuthenticatedExternalIdentity result = provider.authenticate(new GoogleAuthorizationCode("authorization-code"));

		assertThat(result.provider()).isEqualTo(AuthProvider.GOOGLE);
		assertThat(result.providerUserId()).isEqualTo("google-user");
		assertThat(result.providerEmail()).isEqualTo("user@gmail.com");
		assertThat(result.providerDisplayName()).isEqualTo("Google User");
		server.verify();
	}
}
