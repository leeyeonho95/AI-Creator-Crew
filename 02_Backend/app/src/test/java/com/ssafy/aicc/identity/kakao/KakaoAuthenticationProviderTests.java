package com.ssafy.aicc.identity.kakao;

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

class KakaoAuthenticationProviderTests {

	private static final String TOKEN_URI = "https://kakao.test/token";
	private static final String USER_URI = "https://kakao.test/userinfo";
	private MockRestServiceServer server;
	private KakaoAuthenticationProvider provider;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		provider = new KakaoAuthenticationProvider(builder, new KakaoOAuthProperties(
				"rest-api-key", "client-secret", "http://localhost/callback",
				"http://localhost/success", "http://localhost/failure",
				"https://kakao.test/authorize", TOKEN_URI, USER_URI));
	}

	@Test
	void exchangesCodeAndMapsKakaoUserInfo() {
		server.expect(requestTo(TOKEN_URI))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
				.andExpect(content().string(org.hamcrest.Matchers.allOf(
						org.hamcrest.Matchers.containsString("client_id=rest-api-key"),
						org.hamcrest.Matchers.containsString("client_secret=client-secret"),
						org.hamcrest.Matchers.containsString("code=authorization-code"))))
				.andRespond(withSuccess("{\"access_token\":\"kakao-access\"}", MediaType.APPLICATION_JSON));
		server.expect(requestTo(USER_URI))
				.andExpect(header("Authorization", "Bearer kakao-access"))
				.andRespond(withSuccess("""
						{"id":12345,"kakao_account":{"email":"user@kakao.com","profile":{"nickname":"카카오 사용자"}}}
						""", MediaType.APPLICATION_JSON));

		AuthenticatedExternalIdentity result = provider.authenticate(new KakaoAuthorizationCode("authorization-code"));

		assertThat(result.provider()).isEqualTo(AuthProvider.KAKAO);
		assertThat(result.providerUserId()).isEqualTo("12345");
		assertThat(result.providerEmail()).isEqualTo("user@kakao.com");
		assertThat(result.providerDisplayName()).isEqualTo("카카오 사용자");
		server.verify();
	}
}
