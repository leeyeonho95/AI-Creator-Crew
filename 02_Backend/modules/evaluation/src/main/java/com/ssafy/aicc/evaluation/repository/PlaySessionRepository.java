package com.ssafy.aicc.evaluation.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.evaluation.domain.PlaySession;

import jakarta.persistence.LockModeType;

public interface PlaySessionRepository extends JpaRepository<PlaySession, Long> {

	Optional<PlaySession> findBySessionKey(String sessionKey);

	/**
	 * 첫 pick에서 세션 행을 만든다. 같은 세션에 동시 요청이 와도 하나만 삽입되고 나머지는 조용히 넘어간다.
	 * 삽입 직후 {@link #lockBySessionKey}로 다시 읽어 잠근다.
	 */
	@Modifying(flushAutomatically = true)
	@Query(value = """
			INSERT INTO play_sessions (session_key, user_id, style_tag_id, mode, target_pairs,
			                           completed_pairs, status, started_at, created_at, updated_at, version)
			VALUES (:sessionKey, :userId, :styleTagId, :mode, CAST(:targetPairs AS integer),
			        0, 'IN_PROGRESS', :startedAt, :now, :now, 0)
			ON CONFLICT (session_key) DO NOTHING
			""", nativeQuery = true)
	int insertIfAbsent(
			@Param("sessionKey") String sessionKey,
			@Param("userId") long userId,
			@Param("styleTagId") long styleTagId,
			@Param("mode") String mode,
			@Param("targetPairs") Integer targetPairs,
			@Param("startedAt") Instant startedAt,
			@Param("now") Instant now
	);

	/** 세션 완료 보상의 온체인 멱등키. games와 같은 키 공간을 쓴다(결정 D16). */
	@Query(value = "SELECT nextval('reward_claim_id_seq')", nativeQuery = true)
	long nextRewardClaimId();

	/** 같은 세션의 동시 pick을 직렬화한다. 잠금 순서는 세션 → artwork_ratings(ID 오름차순)다. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT s FROM PlaySession s WHERE s.sessionKey = :sessionKey")
	Optional<PlaySession> lockBySessionKey(@Param("sessionKey") String sessionKey);
}
