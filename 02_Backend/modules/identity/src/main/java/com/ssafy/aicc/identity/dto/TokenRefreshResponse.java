package com.ssafy.aicc.identity.dto;

import java.time.Instant;

public record TokenRefreshResponse(Instant accessExpiresAt) {
}
