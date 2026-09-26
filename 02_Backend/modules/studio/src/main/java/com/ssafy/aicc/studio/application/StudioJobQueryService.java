package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 생성 진행 상황 폴링(설계 문서 1절 ②·7절). 2초 간격, 120초 상한으로 프론트가 부른다.
 */
@Service
public class StudioJobQueryService {

	/** 1024² 20스텝 실측 8.6초 + 큐 왕복 0.3초(설계 문서 6절). */
	private static final long BASE_ETA_MILLIS = 8_900L;

	/** 실측의 기준 해상도. 다른 해상도는 픽셀 수 비로 늘린다. */
	private static final int BASE_RESOLUTION = 1024;

	/** 0% 막대는 고장으로 읽힌다. 5부터 시작한다. */
	private static final int PROGRESS_FLOOR = 5;

	/** 100%인데 안 끝난 화면이 제일 나쁘다. running 에서는 95를 넘지 않는다. */
	private static final int PROGRESS_CEILING = 95;

	private final StudioGenerateJobRepository jobRepository;
	private final GeneratedImageUrlPort imageUrlPort;
	private final Clock clock;

	public StudioJobQueryService(
			StudioGenerateJobRepository jobRepository,
			GeneratedImageUrlPort imageUrlPort,
			Clock clock
	) {
		this.jobRepository = jobRepository;
		this.imageUrlPort = imageUrlPort;
		this.clock = clock;
	}

	/**
	 * @param jobId 화면이 들고 있는 `request_id` UUID
	 * @throws BusinessException 없거나 <b>남의 잡이면 똑같이 404 RESOURCE_NOT_FOUND</b>.
	 *         403을 주면 그 jobId가 존재한다는 사실이 새어 나간다(설계 문서 8절)
	 */
	@Transactional(readOnly = true)
	public StudioJobView poll(long userId, String jobId) {
		StudioGenerateJob job = jobRepository.findByRequestId(parse(jobId))
				.filter(found -> found.getUserId() == userId)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.RESOURCE_NOT_FOUND, "생성 요청을 찾을 수 없습니다."));

		return switch (job.getStatus()) {
			case SUCCEEDED -> done(job);
			case FAILED, EXPIRED -> new StudioJobView.Failed(
					job.getErrorCode() == null ? "INTERNAL" : job.getErrorCode(),
					// 실패·만료는 홀드가 풀린 상태다. 상태가 곧 홀드이기 때문이다.
					true);
			// 결과는 왔고 작품 등록을 기다린다. 화면에는 아직 만드는 중으로 보인다
			case QUEUED, RUNNING, RESULT_RECEIVED -> running(job);
		};
	}

	private StudioJobView done(StudioGenerateJob job) {
		if (job.getArtworkId() == null) {
			// 작품이 지워졌다(FK ON DELETE SET NULL). 화면에 보여 줄 것이 없다.
			return new StudioJobView.Failed("ARTWORK_REMOVED", false);
		}
		return new StudioJobView.Done(
				String.valueOf(job.getArtworkId()),
				imageUrlPort.mediumUrl(job.getOutputKey()),
				job.getWidth() == null ? 0 : job.getWidth(),
				job.getHeight() == null ? 0 : job.getHeight());
	}

	/**
	 * 진행률은 합성한다(설계 문서 7절). 실시간 값의 원천은 GPU 박스 안에만 있고, 잡당 초당 1건을
	 * 터널로 나르면서 얻는 것은 2초 폴링이 몇 번 찍는 막대 하나다. 체감을 지배하는 것도
	 * 디노이즈가 아니라 큐 대기다.
	 */
	private StudioJobView running(StudioGenerateJob job) {
		Instant now = clock.instant();
		long elapsedMillis = Math.max(0, Duration.between(job.getCreatedAt(), now).toMillis());
		long etaMillis = estimateMillis(job);

		int progress = PROGRESS_FLOOR + (int) (90L * elapsedMillis / etaMillis);
		Integer etaSec = elapsedMillis >= etaMillis
				// 추정을 넘겼다. 화면이 「약 N초」를 숨긴다 - 틀린 숫자를 계속 보여 주는 것보다 낫다.
				? null
				: (int) Math.max(1, (etaMillis - elapsedMillis) / 1000);
		return new StudioJobView.Running(Math.min(PROGRESS_CEILING, progress), etaSec);
	}

	/** 모델 p50 × 업스케일 계수 × (내 앞의 대기 건수 + 1). */
	private long estimateMillis(StudioGenerateJob job) {
		long upscale = (long) job.getResolution() * job.getResolution()
				/ ((long) BASE_RESOLUTION * BASE_RESOLUTION);
		long ahead = jobRepository.countQueuedBefore(job.getCreatedAt());
		return Math.max(1, BASE_ETA_MILLIS * Math.max(1, upscale) * (ahead + 1));
	}

	private static UUID parse(String jobId) {
		try {
			return UUID.fromString(jobId);
		} catch (IllegalArgumentException | NullPointerException exception) {
			// UUID가 아니면 존재할 수 없는 jobId다. 400이 아니라 404로 맞춰 준다.
			throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND, "생성 요청을 찾을 수 없습니다.");
		}
	}
}
