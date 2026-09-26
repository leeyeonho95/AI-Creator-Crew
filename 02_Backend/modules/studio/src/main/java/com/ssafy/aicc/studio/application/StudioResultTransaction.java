package com.ssafy.aicc.studio.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.domain.StudioJobStatus;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 결과 처리의 DB 부분. 작품 등록(Artwork 가 객체를 내려받아 해시한다)은 이 밖에서 한다 —
 * 비관적 잠금을 쥔 채 네트워크를 기다리면 리퍼와 다음 결과가 그만큼 막힌다.
 */
@Component
class StudioResultTransaction {

	private final StudioGenerateJobRepository jobRepository;

	StudioResultTransaction(StudioGenerateJobRepository jobRepository) {
		this.jobRepository = jobRepository;
	}

	@Transactional(readOnly = true)
	Optional<JobSnapshot> find(UUID requestId) {
		return jobRepository.findByRequestId(requestId).map(JobSnapshot::of);
	}

	/**
	 * 성공 회신을 RESULT_RECEIVED 로 남긴다. 잠근 뒤 상태를 다시 본다 — 재배달과 리퍼 경합에 대한 멱등성의 근거가
	 * 이 확인이다.
	 *
	 * @return 이번 호출이 받아 둔 잡. 이미 받았거나 끝난 잡이면 비어 있다(재배달이면 재시도 worker 가 이어 간다)
	 */
	@Transactional
	Optional<JobSnapshot> receive(UUID requestId, GpuJobResult result, Instant firstAttemptAt) {
		Optional<StudioGenerateJob> locked = jobRepository.lockByRequestId(requestId)
				.filter(job -> job.getStatus() == StudioJobStatus.QUEUED || job.getStatus() == StudioJobStatus.RUNNING);
		locked.ifPresent(job ->
				job.receiveResult(result.width(), result.height(), result.seed(), result.elapsedMs(), firstAttemptAt));
		return locked.map(JobSnapshot::of);
	}

	/**
	 * 등록을 다시 시도할 잡을 집는다. 집은 잡은 {@code lease} 만큼 다음 시도 시각을 미뤄 두므로, 부르는 동안
	 * 프로세스가 죽어도 그 뒤에 다른 worker 가 다시 집는다.
	 */
	@Transactional
	List<JobSnapshot> claimDue(Instant now, int limit, Duration lease) {
		List<UUID> due = jobRepository.lockDueResults(now, limit);
		if (due.isEmpty()) {
			return List.of();
		}
		List<StudioGenerateJob> jobs = jobRepository.findAllByRequestIdIn(due);
		jobs.forEach(job -> job.leaseRegistration(now.plus(lease)));
		return jobs.stream().map(JobSnapshot::of).toList();
	}

	/** @return 이번 호출이 잡을 끝냈으면 true */
	@Transactional
	boolean succeed(UUID requestId, long artworkId, Instant now) {
		Optional<StudioGenerateJob> locked = jobRepository.lockByRequestId(requestId)
				.filter(job -> job.getStatus() == StudioJobStatus.RESULT_RECEIVED);
		locked.ifPresent(job -> job.succeed(artworkId, now));
		return locked.isPresent();
	}

	/**
	 * 등록 실패를 적고 다음 시도를 미룬다. 한도를 넘기면 FAILED 로 닫아 홀드를 푼다.
	 *
	 * @return 이번 호출로 잡이 실패로 닫혔으면 true
	 */
	@Transactional
	boolean postpone(UUID requestId, String error, Instant now, int maxAttempts, Duration nextDelay) {
		Optional<StudioGenerateJob> locked = jobRepository.lockByRequestId(requestId)
				.filter(job -> job.getStatus() == StudioJobStatus.RESULT_RECEIVED);
		if (locked.isEmpty()) {
			return false;
		}
		StudioGenerateJob job = locked.get();
		job.postponeRegistration(error, now.plus(nextDelay));
		if (job.getResultAttempts() >= maxAttempts) {
			job.fail(StudioResultService.REGISTRATION_FAILED, error, now);
			return true;
		}
		return false;
	}

	/** 홀드도 같이 풀린다 — 상태가 곧 홀드다. */
	@Transactional
	boolean fail(UUID requestId, String errorCode, String message, Instant now) {
		Optional<StudioGenerateJob> locked = jobRepository.lockByRequestId(requestId)
				.filter(job -> !job.getStatus().isTerminal());
		locked.ifPresent(job -> job.fail(errorCode, message, now));
		return locked.isPresent();
	}

	record JobSnapshot(
			UUID requestId, long userId, String outputKey, String prompt, String modelId,
			Integer width, Integer height, Long seed, int resultAttempts, boolean terminal) {

		static JobSnapshot of(StudioGenerateJob job) {
			return new JobSnapshot(
					job.getRequestId(), job.getUserId(), job.getOutputKey(), job.getPrompt(), job.getModelId(),
					job.getWidth(), job.getHeight(), job.getSeed(), job.getResultAttempts(),
					job.getStatus().isTerminal());
		}
	}
}
