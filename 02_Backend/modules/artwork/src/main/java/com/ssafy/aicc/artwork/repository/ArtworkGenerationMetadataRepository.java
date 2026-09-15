package com.ssafy.aicc.artwork.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;

public interface ArtworkGenerationMetadataRepository extends JpaRepository<ArtworkGenerationMetadata, Long> {
}

