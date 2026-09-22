package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.studio.application.StudioGenerateTransaction.QueuedJob;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 생성 요청을 받아 토큰을 잡고 큐에 넣는다(설계 문서 1절 ①).
 *
 * <p>{@code @Transactional} 을 붙이지 않는다. 큐 발행은 DB 커밋 뒤라야 하기 때문이다.
 * {@code VotePickService}·{@code PlayFinishService} 와 같은 갈래다.
 *
 * <p><b>차감은 생성 뒤에 한다.</b> 먼저 태우면 실패했을 때 돌려줄 방법이 없다 —
 * `CrewToken` 의 발행 경로는 보상 3종뿐이고 전부 소진 가드가 걸려 있어 환불용 역발행이
 * 불가능하다(설계 문서 1절).
 */
@Service
public class StudioGenerateService {

	private static final Logger log = LoggerFactory.getLogger(StudioGenerateService.class);

	/**
	 * 워커에게 무작위 seed를 맡긴다. 실제로 쓴 값이 결과에 담겨 오고, 그 값을 넣으면 재현된다.
	 *
	 * <p>화면이 시드를 주면 그 값을 그대로 보낸다 — 「같은 시드로 다시 뽑기」가 그 경로다.
	 */
	private static final long RANDOM_SEED = -1L;

	private final StudioGenerateTransaction transaction;
	private final GpuJobPublisher publisher;
	private final Clock clock;

	public StudioGenerateService(StudioGenerateTransaction transaction, GpuJobPublisher publisher, Clock clock) {
		this.transaction = transaction;
		this.publisher = publisher;
		this.clock = clock;
	}

	public StudioGenerateResult generate(StudioGenerateCommand command) {
		Instant now = clock.instant();
		QueuedJob queued = transaction.queue(command, now);
		StudioGenerateJob job = queued.job();

		try {
			publisher.publishGenerate(new GpuJobPublisher.GenerateJobMessage(
					job.getRequestId().toString(),
					job.getOutputKey(),
					job.getDeadlineAt(),
					job.getPrompt(),
					job.getNegative(),
					job.getModelId(),
					job.getAspect(),
					job.getResolution(),
					// 잡에 적힌 값이 정본이다. 화면이 안 줬으면 queue() 가 -1 을 넣어 뒀다.
					job.getSeed() == null ? RANDOM_SEED : job.getSeed()));
		} catch (RuntimeException exception) {
			// 잡은 이미 커밋됐다. 그대로 두면 리퍼가 90초 뒤에나 홀드를 푼다.
			log.error("생성 작업 발행 실패 jobId={}", job.getRequestId(), exception);
			transaction.abandon(job.getRequestId(), "QUEUE_UNAVAILABLE", exception.getMessage(), clock.instant());
			throw new BusinessException(
					CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 생성 요청을 받을 수 없습니다.");
		}

		return new StudioGenerateResult(
				job.getRequestId().toString(), job.getHoldAmount(), queued.availableAfterHold());
	}
}
