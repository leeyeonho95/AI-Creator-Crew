package com.ssafy.aicc.artwork.web.dto;

import java.util.List;

public record MyArtworkListResponse(
		List<MyArtworkResponse> items,
		long total,
		int page,
		int size
) {
	public MyArtworkListResponse {
		items = List.copyOf(items);
	}
}
