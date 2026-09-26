package com.ssafy.aicc.identity.google;

import com.fasterxml.jackson.annotation.JsonProperty;

record GoogleTokenResponse(@JsonProperty("access_token") String accessToken) {
}
