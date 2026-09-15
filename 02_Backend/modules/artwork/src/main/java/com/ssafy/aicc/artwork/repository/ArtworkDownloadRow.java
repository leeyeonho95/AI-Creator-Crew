package com.ssafy.aicc.artwork.repository;

public record ArtworkDownloadRow(
		String imageObjectKey,
		String originalFilename,
		String contentType
) {
}
