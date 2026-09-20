package com.ssafy.aicc.artwork.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.ssafy.aicc.artwork.domain.Artwork;

import jakarta.persistence.LockModeType;

public interface ArtworkRepository extends JpaRepository<Artwork, Long> {

	boolean existsByImageObjectKey(String imageObjectKey);

	Optional<Artwork> findByCreatorIdAndImageSha256Hash(Long creatorId, String imageSha256Hash);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select artwork from Artwork artwork where artwork.id = :artworkId")
	Optional<Artwork> findByIdForUpdate(@Param("artworkId") Long artworkId);
}
