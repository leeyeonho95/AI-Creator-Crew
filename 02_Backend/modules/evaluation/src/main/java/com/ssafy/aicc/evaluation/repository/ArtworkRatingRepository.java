package com.ssafy.aicc.evaluation.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.evaluation.domain.ArtworkRating;

import jakarta.persistence.LockModeType;

public interface ArtworkRatingRepository extends JpaRepository<ArtworkRating, Long> {

	/**
	 * 첫 경기인 작품의 행을 초기값으로 만든다. 동시 요청이 와도 하나만 삽입된다.
	 * 반드시 artwork_id 오름차순으로 호출해 교착을 피한다.
	 */
	@Modifying(flushAutomatically = true)
	@Query(value = """
			INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count,
			                             algorithm_version, updated_at)
			VALUES (:artworkId, :ratingMilli, 0, 0, 0, :algorithmVersion, :now)
			ON CONFLICT (artwork_id) DO NOTHING
			""", nativeQuery = true)
	int insertIfAbsent(
			@Param("artworkId") long artworkId,
			@Param("ratingMilli") long ratingMilli,
			@Param("algorithmVersion") String algorithmVersion,
			@Param("now") Instant now
	);

	/** 갱신 전 두 행을 잠근다. ID 오름차순으로 정렬해 교착을 피한다. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM ArtworkRating r WHERE r.artworkId IN :artworkIds ORDER BY r.artworkId")
	List<ArtworkRating> lockAllByArtworkIds(@Param("artworkIds") Collection<Long> artworkIds);
}
