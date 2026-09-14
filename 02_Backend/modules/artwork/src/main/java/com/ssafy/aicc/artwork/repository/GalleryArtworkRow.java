package com.ssafy.aicc.artwork.repository;

import java.time.OffsetDateTime;

public record GalleryArtworkRow(Long id, String imageObjectKey, int width, int height, Long styleId, OffsetDateTime createdAt) {
}
