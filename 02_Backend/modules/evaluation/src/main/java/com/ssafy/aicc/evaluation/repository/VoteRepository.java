package com.ssafy.aicc.evaluation.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.ssafy.aicc.evaluation.domain.Vote;

public interface VoteRepository extends JpaRepository<Vote, Long> {

	/** 재전송 멱등 판정에 쓴다. 원문 pairId가 아니라 SHA-256 hex로 찾는다. */
	Optional<Vote> findByPairTokenHash(String pairTokenHash);

	/** Rating 적용 순서. artwork_ratings 잠금 안에서 발급해 재계산 순서와 일치시킨다. */
	@Query(value = "SELECT nextval('vote_processing_seq')", nativeQuery = true)
	long nextProcessingSequence();
}
