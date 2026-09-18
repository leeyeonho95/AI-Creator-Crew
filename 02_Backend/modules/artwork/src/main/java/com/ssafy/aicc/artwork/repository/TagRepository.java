package com.ssafy.aicc.artwork.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;

public interface TagRepository extends JpaRepository<Tag, Long> {

	Optional<Tag> findByCategoryAndCode(TagCategory category, String code);

	List<Tag> findAllByCategoryAndActiveTrueOrderById(TagCategory category);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT tag FROM Tag tag WHERE tag.category IN :categories ORDER BY tag.id")
	List<Tag> findAllTaxonomyTagsForUpdate(@Param("categories") Set<TagCategory> categories);

	@Query(value = """
			SELECT t.id AS id,
			       t.display_name AS name,
			       t.code AS slug,
			       t.sort_order AS "sortOrder",
			       t.active AS active,
			       COUNT(a.id) AS "workCount"
			FROM tags t
			LEFT JOIN artwork_tags at ON at.tag_id = t.id
			LEFT JOIN artworks a ON a.id = at.artwork_id
			    AND a.status = 'ACTIVE'
			    AND a.hidden = false
			WHERE t.category = 'STYLE'
			  AND t.active = true
			GROUP BY t.id, t.display_name, t.code, t.sort_order, t.active
			ORDER BY t.sort_order, t.id
			""", nativeQuery = true)
	List<StyleCatalogProjection> findStyleCatalog();

	@Query(value = """
			SELECT candidate.display_name AS tag, COUNT(DISTINCT candidate_link.artwork_id) AS "workCount"
			FROM tags candidate
			JOIN artwork_tags candidate_link ON candidate_link.tag_id = candidate.id
			JOIN artworks artwork ON artwork.id = candidate_link.artwork_id
			WHERE candidate.category = 'HASHTAG'
			  AND candidate.active = true
			  AND artwork.status = 'ACTIVE'
			  AND artwork.hidden = false
			GROUP BY candidate.id, candidate.display_name
			ORDER BY COUNT(DISTINCT candidate_link.artwork_id) DESC, candidate.display_name, candidate.id
			""", nativeQuery = true)
	List<TagSuggestionProjection> findPopularHashtags(Pageable pageable);

	@Query(value = """
			SELECT candidate.display_name AS tag, COUNT(DISTINCT candidate_link.artwork_id) AS "workCount"
			FROM tags candidate
			JOIN artwork_tags candidate_link ON candidate_link.tag_id = candidate.id
			JOIN artworks artwork ON artwork.id = candidate_link.artwork_id
			WHERE candidate.category = 'HASHTAG'
			  AND candidate.active = true
			  AND artwork.status = 'ACTIVE'
			  AND artwork.hidden = false
			  AND candidate.code NOT IN (:selectedCodes)
			  AND candidate_link.artwork_id IN (
			      SELECT selected_link.artwork_id
			      FROM artwork_tags selected_link
			      JOIN tags selected ON selected.id = selected_link.tag_id
			      WHERE selected.category = 'HASHTAG'
			        AND selected.active = true
			        AND selected.code IN (:selectedCodes)
			      GROUP BY selected_link.artwork_id
			      HAVING COUNT(DISTINCT selected.code) = :selectedCount
			  )
			GROUP BY candidate.id, candidate.display_name
			ORDER BY COUNT(DISTINCT candidate_link.artwork_id) DESC, candidate.display_name, candidate.id
			""", nativeQuery = true)
	List<TagSuggestionProjection> findCoOccurringHashtags(
			@Param("selectedCodes") List<String> selectedCodes,
			@Param("selectedCount") long selectedCount,
			Pageable pageable
	);
}
