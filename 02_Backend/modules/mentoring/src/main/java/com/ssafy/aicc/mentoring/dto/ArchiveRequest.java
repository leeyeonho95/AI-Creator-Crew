package com.ssafy.aicc.mentoring.dto;

import jakarta.validation.constraints.NotNull;

public record ArchiveRequest(@NotNull Boolean archived) {
}
