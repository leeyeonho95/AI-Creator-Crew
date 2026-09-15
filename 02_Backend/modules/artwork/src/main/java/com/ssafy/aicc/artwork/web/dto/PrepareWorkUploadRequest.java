package com.ssafy.aicc.artwork.web.dto;

import java.util.List;

import com.ssafy.aicc.artwork.domain.PromptVisibility;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record PrepareWorkUploadRequest(
		@NotBlank @Size(max = 150) String title,
		@Size(max = 500) String description,
		@NotBlank String prompt,
		@NotBlank @Size(max = 150) String model,
		@Size(max = 100) String seed,
		@NotNull PromptVisibility promptVisibility,
		String promptPriceRaw,
		@NotNull Long primaryStyleId,
		@Size(max = 2) List<@NotNull Long> subStyleIds,
		@Size(max = 10) List<@NotBlank @Size(max = 100) String> hashtags,
		@NotNull @Valid FileDeclaration file
) {
	public PrepareWorkUploadRequest {
		subStyleIds = subStyleIds == null ? List.of() : List.copyOf(subStyleIds);
		hashtags = hashtags == null ? List.of() : List.copyOf(hashtags);
	}

	public record FileDeclaration(
			@NotBlank @Size(max = 255) String filename,
			@NotBlank @Size(max = 100) String contentType,
			@Positive long sizeBytes
	) {
	}
}
