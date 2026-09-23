package com.ssafy.aicc.identity.token;

public record RefreshSession(String sessionId, Long userId, String tokenId) {
}
