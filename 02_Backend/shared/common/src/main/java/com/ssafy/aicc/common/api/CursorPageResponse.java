package com.ssafy.aicc.common.api;

import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;

public record CursorPageResponse<T>(
		List<T> items,
		String nextCursor,
		boolean hasNext,
		@JsonInclude(JsonInclude.Include.NON_NULL) Long total
) {

	public CursorPageResponse {
		items = List.copyOf(Objects.requireNonNull(items));
		if (hasNext && (nextCursor == null || nextCursor.isBlank())) {
			throw new IllegalArgumentException("nextCursor is required when hasNext is true");
		}
		if (!hasNext && nextCursor != null) {
			throw new IllegalArgumentException("nextCursor must be null when hasNext is false");
		}
		if (total != null && total < 0) {
			throw new IllegalArgumentException("total must not be negative");
		}
	}

	public static <T> CursorPageResponse<T> of(List<T> items, String nextCursor, boolean hasNext) {
		return new CursorPageResponse<>(items, nextCursor, hasNext, null);
	}

	public static <T> CursorPageResponse<T> withTotal(
			List<T> items,
			String nextCursor,
			boolean hasNext,
			long total
	) {
		return new CursorPageResponse<>(items, nextCursor, hasNext, total);
	}
}
