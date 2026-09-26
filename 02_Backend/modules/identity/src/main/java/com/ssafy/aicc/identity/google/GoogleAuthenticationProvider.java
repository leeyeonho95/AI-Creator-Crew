package com.ssafy.aicc.identity.google;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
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
public class GoogleAuthenticationProvider implements ExternalAuthenticationProvider<GoogleAuthorizationCode> {

	private final RestClient restClient;
	private final GoogleOAuthProperties properties;

	@Autowired
	public GoogleAuthenticationProvider(GoogleOAuthProperties properties) {
		this(RestClient.builder(), properties);
	}

	GoogleAuthenticationProvider(RestClient.Builder builder, GoogleOAuthProperties properties) {
		this.restClient = builder.build();
		this.properties = properties;
	}

	@Override
	public AuthProvider provider() {
		return AuthProvider.GOOGLE;
	}

	@Override
	public AuthenticatedExternalIdentity authenticate(GoogleAuthorizationCode credentials) {
		requireConfigured();
		try {
			GoogleTokenResponse token = exchange(credentials.code());
			if (token == null || token.accessToken() == null || token.accessToken().isBlank()) {
				throw new BusinessException(IdentityErrorCode.GOOGLE_AUTHENTICATION_FAILED);
			}
			GoogleUserInfoResponse user = fetchUser(token.accessToken());
			if (user == null || user.sub() == null || user.sub().isBlank()) {
				throw new BusinessException(IdentityErrorCode.GOOGLE_AUTHENTICATION_FAILED);
			}
			return new AuthenticatedExternalIdentity(AuthProvider.GOOGLE, user.sub(), user.email(), user.name());
		} catch (BusinessException exception) {
			throw exception;
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().is4xxClientError()) {
				throw new BusinessException(IdentityErrorCode.GOOGLE_AUTHENTICATION_FAILED);
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	private GoogleTokenResponse exchange(String code) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "authorization_code");
		form.add("client_id", properties.clientId());
		form.add("client_secret", properties.clientSecret());
		form.add("redirect_uri", properties.redirectUri());
		form.add("code", code);
		return restClient.post().uri(properties.tokenUri())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form).retrieve().body(GoogleTokenResponse.class);
	}

	private GoogleUserInfoResponse fetchUser(String accessToken) {
		return restClient.get().uri(properties.userInfoUri())
				.headers(headers -> headers.setBearerAuth(accessToken))
				.retrieve().body(GoogleUserInfoResponse.class);
	}

	private void requireConfigured() {
		if (!properties.configured()) {
			throw new IllegalStateException("Google OAuth credentials are not configured");
		}
	}
}
