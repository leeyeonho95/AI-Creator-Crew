package com.ssafy.aicc.identity.kakao;

import com.fasterxml.jackson.annotation.JsonProperty;

record KakaoTokenResponse(@JsonProperty("access_token") String accessToken) {
}
