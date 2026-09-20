package com.ssafy.aicc.artwork.web.dto;

import jakarta.validation.constraints.NotNull;

public record ChangeMyArtworkVisibilityRequest(
		@NotNull Boolean isHidden
) {
}
