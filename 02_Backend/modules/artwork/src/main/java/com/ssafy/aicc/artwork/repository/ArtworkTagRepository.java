package com.ssafy.aicc.artwork.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.ArtworkTagId;

public interface ArtworkTagRepository extends JpaRepository<ArtworkTag, ArtworkTagId> {

	List<ArtworkTag> findAllByIdArtworkId(Long artworkId);

	List<ArtworkTag> findAllByIdTagId(Long tagId);
}
