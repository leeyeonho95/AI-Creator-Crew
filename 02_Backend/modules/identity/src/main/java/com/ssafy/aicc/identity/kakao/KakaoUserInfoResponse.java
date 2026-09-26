package com.ssafy.aicc.identity.kakao;

import com.fasterxml.jackson.annotation.JsonProperty;

record KakaoUserInfoResponse(Long id, @JsonProperty("kakao_account") KakaoAccount kakaoAccount) {

	record KakaoAccount(String email, Profile profile) {
	}

	record Profile(String nickname) {
	}

	String email() {
		return kakaoAccount == null ? null : kakaoAccount.email();
	}

	String nickname() {
		return kakaoAccount == null || kakaoAccount.profile() == null
				? null : kakaoAccount.profile().nickname();
	}
}
