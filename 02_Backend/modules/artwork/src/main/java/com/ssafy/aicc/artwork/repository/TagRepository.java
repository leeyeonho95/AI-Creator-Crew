package com.ssafy.aicc.artwork.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;

public interface TagRepository extends JpaRepository<Tag, Long> {

	Optional<Tag> findByCategoryAndCode(TagCategory category, String code);

	List<Tag> findAllByCategoryAndActiveTrueOrderById(TagCategory category);
}

