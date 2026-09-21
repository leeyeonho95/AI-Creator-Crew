package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.studio.domain.StudioGenerateJob;
import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 데드라인을 넘긴 잡을 내리고 홀드를 푼다(설계 문서 6절).
 *
 * <p>없으면 토큰이 영원히 잡힌 채로 남는다. 터널이 끊겨 결과가 아예 오지 않는 경우가
 * 그것이고, 프론트의 「토큰은 곧 돌아옵니다」 문구를 실제로 지키는 것이 이 클래스다.
 *
 * <p>스케줄 등록은 app이 한다. 테스트에서 저절로 돌면 남의 잡을 건드린다.
 */
@Component
public class StudioJobReaper {

	private static final Logger log = LoggerFactory.getLogger(StudioJobReaper.class);

	/** 한 번에 다 집으면 긴 트랜잭션이 된다. 남으면 다음 주기가 가져간다. */
	private static final Limit BATCH = Limit.of(100);

	private final StudioGenerateJobRepository jobRepository;
	private final Clock clock;

	public StudioJobReaper(StudioGenerateJobRepository jobRepository, Clock clock) {
		this.jobRepository = jobRepository;
		this.clock = clock;
	}

	/** @return 이번에 내린 잡 수 */
	@Transactional
	public int reap() {
		List<StudioGenerateJob> expired = jobRepository.findExpired(clock.instant(), BATCH);
		for (StudioGenerateJob job : expired) {
			job.expire(clock.instant());
		}
		if (!expired.isEmpty()) {
			log.info("데드라인이 지난 생성 작업 {}건의 홀드를 풀었습니다", expired.size());
		}
		return expired.size();
	}
}
