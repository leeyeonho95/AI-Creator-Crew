package com.ssafy.aicc.evaluation.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.evaluation.domain.Vote;

public interface VoteRepository extends JpaRepository<Vote, Long> {

	/** 재전송 멱등 판정에 쓴다. 원문 pairId가 아니라 SHA-256 hex로 찾는다. */
	Optional<Vote> findByPairTokenHash(String pairTokenHash);

	/** 오늘 저장된 투표 수. 경계는 [from, to)이며 호출자가 KST 자정으로 만든다(api.md 2.2). */
	@Query("SELECT COUNT(v) FROM Vote v WHERE v.voterId = :voterId AND v.votedAt >= :from AND v.votedAt < :to")
	int countVotedBetween(@Param("voterId") long voterId, @Param("from") Instant from, @Param("to") Instant to);

	/** 세션 결과 화면이 쓰는 목록. 고른 작품을 투표한 순서대로 준다(api.md 2.6). */
	@Query("SELECT v.selectedArtworkId FROM Vote v WHERE v.playSessionId = :playSessionId ORDER BY v.votedAt, v.id")
	List<Long> findSelectedArtworkIds(@Param("playSessionId") long playSessionId);

	/** Rating 적용 순서. artwork_ratings 잠금 안에서 발급해 재계산 순서와 일치시킨다. */
	@Query(value = "SELECT nextval('vote_processing_seq')", nativeQuery = true)
	long nextProcessingSequence();
}
