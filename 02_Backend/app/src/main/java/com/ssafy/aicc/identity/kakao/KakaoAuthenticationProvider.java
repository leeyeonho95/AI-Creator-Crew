package com.ssafy.aicc.identity.kakao;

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
public class KakaoAuthenticationProvider implements ExternalAuthenticationProvider<KakaoAuthorizationCode> {

	private final RestClient restClient;
	private final KakaoOAuthProperties properties;

	@Autowired
	public KakaoAuthenticationProvider(KakaoOAuthProperties properties) {
		this(RestClient.builder(), properties);
	}

	KakaoAuthenticationProvider(RestClient.Builder builder, KakaoOAuthProperties properties) {
		this.restClient = builder.build();
		this.properties = properties;
	}

	@Override
	public AuthProvider provider() {
		return AuthProvider.KAKAO;
	}

	@Override
	public AuthenticatedExternalIdentity authenticate(KakaoAuthorizationCode credentials) {
		requireConfigured();
		try {
			KakaoTokenResponse token = exchange(credentials.code());
			if (token == null || token.accessToken() == null || token.accessToken().isBlank()) {
				throw new BusinessException(IdentityErrorCode.KAKAO_AUTHENTICATION_FAILED);
			}
			KakaoUserInfoResponse user = fetchUser(token.accessToken());
			if (user == null || user.id() == null) {
				throw new BusinessException(IdentityErrorCode.KAKAO_AUTHENTICATION_FAILED);
			}
			return new AuthenticatedExternalIdentity(
					AuthProvider.KAKAO, user.id().toString(), user.email(), user.nickname());
		} catch (BusinessException exception) {
			throw exception;
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().is4xxClientError()) {
				throw new BusinessException(IdentityErrorCode.KAKAO_AUTHENTICATION_FAILED);
			}
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		} catch (RestClientException exception) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	private KakaoTokenResponse exchange(String code) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "authorization_code");
		form.add("client_id", properties.clientId());
		form.add("redirect_uri", properties.redirectUri());
		form.add("code", code);
		if (properties.clientSecret() != null && !properties.clientSecret().isBlank()) {
			form.add("client_secret", properties.clientSecret());
		}
		return restClient.post().uri(properties.tokenUri())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form).retrieve().body(KakaoTokenResponse.class);
	}

	private KakaoUserInfoResponse fetchUser(String accessToken) {
		return restClient.get().uri(properties.userInfoUri())
				.headers(headers -> headers.setBearerAuth(accessToken))
				.retrieve().body(KakaoUserInfoResponse.class);
	}

	private void requireConfigured() {
		if (!properties.configured()) {
			throw new IllegalStateException("Kakao OAuth credentials are not configured");
		}
	}
}
