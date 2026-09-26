package com.ssafy.aicc.mentoring.repository;

import java.time.Instant;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.mentoring.domain.MentoringStatus;
import com.ssafy.aicc.mentoring.domain.MentoringThread;

import jakarta.persistence.LockModeType;

public interface MentoringThreadRepository extends JpaRepository<MentoringThread, Long> {

	/** 받은 요청함(SC-21). 최신순. */
	List<MentoringThread> findAllByMentorIdOrderByAskedAtDesc(long mentorId);

	/** 내가 보낸 요청. 멘토 찾기 옆에 붙는다. */
	List<MentoringThread> findAllByAskerIdOrderByAskedAtDesc(long askerId);

	/**
	 * 오늘 이 멘토가 받은 수. 하루 한도를 이걸로 잰다.
	 *
	 * <p><b>거절한 것도 센다.</b> 컨트랙트의 일일 한도가 {@code request()} 횟수로 세기
	 * 때문이다({@code MentoringEscrow._today}) — 여기만 다르게 세면 화면은 「받을 수 있다」고
	 * 하는데 체인이 {@code MentorDailyCap} 으로 거절한다.
	 */
	@Query("SELECT count(t) FROM MentoringThread t"
			+ " WHERE t.mentorId = :mentorId AND t.askedAt >= :since")
	long countAskedSince(@Param("mentorId") long mentorId,
			@Param("since") java.time.OffsetDateTime since);

	/** 응답률·응답시간·답변 수를 한 번에 센다. 목록이 멘토마다 이걸 부르면 N+1 이 된다. */
	@Query("SELECT t FROM MentoringThread t WHERE t.mentorId IN :mentorIds")
	List<MentoringThread> findAllByMentorIds(@Param("mentorIds") List<Long> mentorIds);

	/** 기한이 지난 것을 걷는다. 배치가 쓴다. */
	@Query("SELECT t FROM MentoringThread t"
			+ " WHERE t.status IN (com.ssafy.aicc.mentoring.domain.MentoringStatus.PENDING,"
			+ " com.ssafy.aicc.mentoring.domain.MentoringStatus.ACCEPTED)"
			+ " AND t.expiresAt < :now ORDER BY t.expiresAt")
	List<MentoringThread> findExpired(@Param("now") Instant now, Limit limit);

	@Query("SELECT t FROM MentoringThread t"
			+ " WHERE t.id > :afterId"
			+ " AND t.status IN (com.ssafy.aicc.mentoring.domain.MentoringStatus.PENDING,"
			+ " com.ssafy.aicc.mentoring.domain.MentoringStatus.ACCEPTED)"
			+ " AND t.expiresAt < :now AND t.escrowRequestId IS NOT NULL AND t.chainFailedAt IS NULL"
			+ " ORDER BY t.id")
	List<MentoringThread> findRefundCandidatesAfterId(
			@Param("afterId") long afterId, @Param("now") Instant now, Limit limit);

	/**
	 * 답변은 됐는데 지급이 안 나간 건. 리퍼가 다시 민다.
	 *
	 * <p>답변 시점에 릴레이어가 흔들리면 글은 남고 돈은 못 나간 채로 끝난다. 그대로 두면
	 * <b>멘토가 일을 하고 돈을 못 받는다.</b>
	 */
	@Query("SELECT t FROM MentoringThread t"
			+ " WHERE t.status = com.ssafy.aicc.mentoring.domain.MentoringStatus.ANSWERED"
			+ " AND t.settleTxHash IS NULL"
			+ " AND t.escrowRequestId IS NOT NULL"
			+ " AND t.chainFailedAt IS NULL"
			+ " ORDER BY t.answeredAt")
	List<MentoringThread> findAnsweredWithoutSettlement(Limit limit);

	@Query("SELECT t FROM MentoringThread t"
			+ " WHERE t.id > :afterId"
			+ " AND t.status = com.ssafy.aicc.mentoring.domain.MentoringStatus.ANSWERED"
			+ " AND t.settleTxHash IS NULL AND t.escrowRequestId IS NOT NULL AND t.chainFailedAt IS NULL"
			+ " ORDER BY t.id")
	List<MentoringThread> findAnsweredWithoutSettlementAfterId(@Param("afterId") long afterId, Limit limit);

	boolean existsByEscrowTxHash(String escrowTxHash);

	Optional<MentoringThread> findByEscrowTxHash(String escrowTxHash);

	Optional<MentoringThread> findByEscrowRequestId(BigInteger escrowRequestId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT t FROM MentoringThread t WHERE t.id = :threadId")
	Optional<MentoringThread> lockById(@Param("threadId") long threadId);

	long countByMentorIdAndStatus(long mentorId, MentoringStatus status);
}
