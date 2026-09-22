package com.ssafy.aicc.studio.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioJobStatus;

import jakarta.persistence.LockModeType;

public interface StudioGenerateJobRepository extends JpaRepository<StudioGenerateJob, Long> {

	Optional<StudioGenerateJob> findByRequestId(UUID requestId);

	/**
	 * 결과 소비와 리퍼가 같은 잡을 동시에 집을 수 있다. 둘 중 하나만 종료 상태로 바꾸게 잠근다.
	 * 잠근 뒤 상태를 다시 확인하는 것이 멱등성의 근거다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT j FROM StudioGenerateJob j WHERE j.requestId = :requestId")
	Optional<StudioGenerateJob> lockByRequestId(@Param("requestId") UUID requestId);

	/**
	 * 아직 정산되지 않은 채 잡혀 있는 금액. 가용 잔액 = 온체인 balanceOf - 이 값이다.
	 *
	 * <p>성공한 잡의 홀드는 <b>{@code holdFloor} 이후에 끝난 것만</b> 센다. settle(소각 서명)이
	 * 아직 없어서 {@code settledAt} 을 채우는 경로가 없는데, 그대로 두면 생성에 성공할 때마다
	 * 가용 잔액이 영구히 줄어 몇 번 만에 사용자가 잠긴다. 설계 문서 6절의 「홀드 만료 30분」이
	 * 이것이고, 30분이 지나면 청구를 포기한 것으로 본다.
	 *
	 * <p>coalesce 가 없으면 잡이 하나도 없는 사용자에게 null이 온다.
	 *
	 * @param holdFloor 이 시각 이전에 끝난 성공 잡의 홀드는 만료된 것으로 본다
	 */
	@Query("SELECT coalesce(sum(j.holdAmount), 0) FROM StudioGenerateJob j"
			+ " WHERE j.userId = :userId"
			+ " AND j.settledAt IS NULL"
			+ " AND (j.status IN (com.ssafy.aicc.studio.domain.StudioJobStatus.QUEUED,"
			+ "                   com.ssafy.aicc.studio.domain.StudioJobStatus.RUNNING)"
			+ "      OR (j.status = com.ssafy.aicc.studio.domain.StudioJobStatus.SUCCEEDED"
			+ "          AND j.completedAt > :holdFloor))")
	long sumActiveHolds(@Param("userId") long userId, @Param("holdFloor") Instant holdFloor);

	/**
	 * 같은 사용자의 생성 요청을 직렬화한다. 잔액 확인과 잡 INSERT 사이에 잠금이 없으면
	 * 두 탭에서 동시에 눌렀을 때 <b>둘 다 같은 잔액을 보고 통과한다</b> — READ COMMITTED 라
	 * 서로의 미커밋 홀드가 보이지 않기 때문이다.
	 *
	 * <p>행이 아니라 권고 잠금을 쓴다. 잡이 아직 없는 사용자에게는 잠글 행이 없고,
	 * {@code users} 행을 잠그면 로그인·닉네임 변경 같은 무관한 경로와 엉킨다.
	 * 첫 인자는 스튜디오 네임스페이스이고, 트랜잭션이 끝나면 자동으로 풀린다.
	 */
	@Query(value = "SELECT pg_advisory_xact_lock(4021, CAST(:userId AS integer))", nativeQuery = true)
	void lockUserForGeneration(@Param("userId") long userId);

	/**
	 * 리퍼가 훑을 잡. 한 번에 다 집으면 긴 트랜잭션이 되므로 끊어 가져간다.
	 *
	 * <p>idx_studio_jobs_deadline 의 부분 인덱스 조건과 같은 상태 목록이어야 인덱스를 탄다.
	 *
	 * <p><b>잠그고 읽는다.</b> 잠그지 않으면 읽은 뒤 커밋하는 사이에 결과 소비가 같은 행을
	 * SUCCEEDED 로 바꿔도, 커밋 시점의 dirty-check UPDATE 가 그 위에 EXPIRED 를 덮어쓴다.
	 * 그러면 홀드는 풀렸는데 작품은 살아 있는 공짜 이미지가 된다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT j FROM StudioGenerateJob j"
			+ " WHERE j.status IN (com.ssafy.aicc.studio.domain.StudioJobStatus.QUEUED,"
			+ "                    com.ssafy.aicc.studio.domain.StudioJobStatus.RUNNING)"
			+ " AND j.deadlineAt < :now"
			+ " ORDER BY j.deadlineAt")
	List<StudioGenerateJob> findExpired(@Param("now") Instant now, Limit limit);

	List<StudioGenerateJob> findAllByUserIdAndStatusOrderByCreatedAtDesc(long userId, StudioJobStatus status);

	/**
	 * 해시는 받았는데 아직 확정 못 한 잡. {@code StudioSettleConfirmer} 가 마무리한다.
	 *
	 * <p>화면이 {@code PENDING} 을 받고 떠나면 다시 물어볼 사람이 없다. 이 조회가 없으면
	 * 그 잡은 <b>영원히 홀드를 쥔 채로</b> 리퍼의 30분을 기다린다 — 태운 토큰은 돌아오지
	 * 않는데 홀드만 풀리는, 두 번 내는 모양이 된다.
	 */
	@Query("SELECT j FROM StudioGenerateJob j"
			+ " WHERE j.settleTxHash IS NOT NULL AND j.settledAt IS NULL"
			+ " ORDER BY j.id")
	List<StudioGenerateJob> findPendingSettlements(Limit limit);

	/**
	 * 내 앞에 몇 건이 대기 중인가. 진행률 추정이 쓴다.
	 *
	 * <p>사용자별이 아니라 전체다. GPU는 하나이고 워커 prefetch가 1이라 모든 사용자의
	 * 대기열이 한 줄이다(05_ML/config.py PREFETCH).
	 */
	@Query("SELECT count(j) FROM StudioGenerateJob j"
			+ " WHERE j.status = com.ssafy.aicc.studio.domain.StudioJobStatus.QUEUED"
			+ " AND j.createdAt < :createdAt")
	long countQueuedBefore(@Param("createdAt") Instant createdAt);
}
