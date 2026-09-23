package com.ssafy.aicc.identity.ssafy;

import org.springframework.http.MediaType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.application.AuthenticatedExternalIdentity;
import com.ssafy.aicc.identity.application.ExternalAuthenticationProvider;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.error.IdentityErrorCode;

@Component
public class SsafyAuthenticationProvider implements ExternalAuthenticationProvider<SsafyAuthorizationCode> {

	private final RestClient restClient;
	private final SsafyOAuthProperties properties;

	@Autowired
	public SsafyAuthenticationProvider(SsafyOAuthProperties properties) {
		this(RestClient.builder(), properties);
	}

	SsafyAuthenticationProvider(RestClient.Builder builder, SsafyOAuthProperties properties) {
		this.restClient = builder.build();
		this.properties = properties;
	}

	@Override
	public AuthProvider provider() {
		return AuthProvider.SSAFY;
	}

	@Override
	public AuthenticatedExternalIdentity authenticate(SsafyAuthorizationCode credentials) {
		requireConfigured();
		try {
			SsafyTokenResponse token = exchange(credentials.code());
			if (token == null || token.accessToken() == null || token.accessToken().isBlank()) {
				throw new BusinessException(IdentityErrorCode.SSAFY_AUTHENTICATION_FAILED);
			}
			SsafyUserInfoResponse user = fetchUser(token.accessToken());
			if (user == null || user.userId() == null || user.userId().isBlank()) {
				throw new BusinessException(IdentityErrorCode.SSAFY_AUTHENTICATION_FAILED);
			}
			return new AuthenticatedExternalIdentity(AuthProvider.SSAFY, user.userId(), user.email(), user.name());
		} catch (BusinessException exception) {
			throw exception;
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().is4xxClientError()) {
				throw new BusinessException(IdentityErrorCode.SSAFY_AUTHENTICATION_FAILED);
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	private SsafyTokenResponse exchange(String code) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "authorization_code");
		form.add("client_id", properties.clientId());
		form.add("client_secret", properties.clientSecret());
		form.add("redirect_uri", properties.redirectUri());
		form.add("code", code);
		return restClient.post().uri(properties.tokenUri())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form).retrieve().body(SsafyTokenResponse.class);
	}

	private SsafyUserInfoResponse fetchUser(String accessToken) {
		return restClient.get().uri(properties.userInfoUri())
				.headers(headers -> headers.setBearerAuth(accessToken))
				.retrieve().body(SsafyUserInfoResponse.class);
	}

	private void requireConfigured() {
		if (!properties.configured()) {
			throw new IllegalStateException("SSAFY OAuth credentials are not configured");
		}
	}
}
