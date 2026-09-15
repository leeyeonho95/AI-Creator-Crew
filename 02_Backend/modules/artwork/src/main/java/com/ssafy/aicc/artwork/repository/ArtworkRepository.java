package com.ssafy.aicc.artwork.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.Artwork;

public interface ArtworkRepository extends JpaRepository<Artwork, Long> {

	boolean existsByImageObjectKey(String imageObjectKey);

	Optional<Artwork> findByCreatorIdAndImageSha256Hash(Long creatorId, String imageSha256Hash);
}

