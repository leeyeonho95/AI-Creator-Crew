package com.ssafy.aicc.mentoring.dto;

import jakarta.validation.constraints.NotNull;

public record RateRequest(@NotNull Boolean helpful) {
}
