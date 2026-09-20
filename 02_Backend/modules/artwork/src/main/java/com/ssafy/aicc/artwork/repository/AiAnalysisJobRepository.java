package com.ssafy.aicc.artwork.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ssafy.aicc.artwork.domain.AiAnalysisJob;

public interface AiAnalysisJobRepository extends JpaRepository<AiAnalysisJob, Long> {

	Optional<AiAnalysisJob> findByArtworkIdAndRevision(Long artworkId, int revision);

	Optional<AiAnalysisJob> findByRequestId(UUID requestId);

	Optional<AiAnalysisJob> findTopByArtworkIdOrderByRevisionDesc(Long artworkId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select job from AiAnalysisJob job where job.id = :jobId")
	Optional<AiAnalysisJob> findByIdForUpdate(@Param("jobId") Long jobId);

	@Query("""
			select job.id
			from AiAnalysisJob job
			where job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.QUEUED
			   or (job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.RETRY_WAIT
			       and job.nextRetryAt <= :now)
			   or (job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.RUNNING
			       and job.leaseUntil <= :now)
			order by job.createdAt asc, job.id asc
			""")
	List<Long> findClaimCandidates(@Param("now") OffsetDateTime now, Pageable pageable);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update AiAnalysisJob job
			set job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.RUNNING,
			    job.startedAt = coalesce(job.startedAt, :now),
			    job.leaseUntil = :leaseUntil,
			    job.nextRetryAt = null,
			    job.attemptCount = job.attemptCount + 1,
			    job.version = job.version + 1
			where job.id = :jobId
			  and (
			       job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.QUEUED
			       or (job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.RETRY_WAIT
			           and job.nextRetryAt <= :now)
			       or (job.status = com.ssafy.aicc.artwork.domain.AiAnalysisJobStatus.RUNNING
			           and job.leaseUntil <= :now)
			  )
			""")
	int claim(
			@Param("jobId") Long jobId,
			@Param("now") OffsetDateTime now,
			@Param("leaseUntil") OffsetDateTime leaseUntil
	);
}
