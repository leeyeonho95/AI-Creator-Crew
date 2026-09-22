package com.ssafy.aicc.studio.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 결과 처리의 DB 부분. 객체를 내려받아 해시하는 일(1.3MB)은 이 밖에서 한다 —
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
	 * 잠근 뒤 상태를 다시 본다. 이미 끝난 잡이면 아무것도 하지 않는다 —
	 * 재배달과 리퍼 경합에 대한 멱등성의 근거가 이 확인이다.
	 *
	 * @return 이번 호출이 잡을 끝냈으면 true
	 */
	@Transactional
	boolean succeed(UUID requestId, long artworkId, GpuJobResult result, Instant now) {
		Optional<StudioGenerateJob> locked = jobRepository.lockByRequestId(requestId)
				.filter(job -> !job.getStatus().isTerminal());
		locked.ifPresent(job ->
				job.succeed(artworkId, result.width(), result.height(), result.seed(), result.elapsedMs(), now));
		return locked.isPresent();
	}

	/** 홀드도 같이 풀린다 — 상태가 곧 홀드다. */
	@Transactional
	boolean fail(UUID requestId, String errorCode, String message, Instant now) {
		Optional<StudioGenerateJob> locked = jobRepository.lockByRequestId(requestId)
				.filter(job -> !job.getStatus().isTerminal());
		locked.ifPresent(job -> job.fail(errorCode, message, now));
		return locked.isPresent();
	}

	record JobSnapshot(long userId, String outputKey, String prompt, String modelId, boolean terminal) {

		static JobSnapshot of(StudioGenerateJob job) {
			return new JobSnapshot(
					job.getUserId(), job.getOutputKey(), job.getPrompt(), job.getModelId(),
					job.getStatus().isTerminal());
		}
	}
}
