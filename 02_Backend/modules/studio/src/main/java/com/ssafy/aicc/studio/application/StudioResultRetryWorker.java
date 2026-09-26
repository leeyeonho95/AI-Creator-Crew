package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import com.ssafy.aicc.studio.application.StudioResultTransaction.JobSnapshot;

/**
 * RESULT_RECEIVED 로 남은 잡의 작품 등록을 다시 부른다(MSA 5단계, 상위 설계 §11 "생성 성공 후 Artwork 등록 실패").
 *
 * <p>스케줄 등록은 실행 파일이 한다(리퍼와 같다). 여러 프로세스가 같이 돌아도 한 잡은 한 곳만 집는다.
 */
@Component
public class StudioResultRetryWorker {

	/**
	 * 한 번에 다 집으면 긴 주기가 된다. 남으면 다음 주기가 가져간다. 한 건이 읽기 한도(10초)를 다 써도 임대(2분) 안에
	 * 끝나야 다른 worker 가 같은 잡을 겹쳐 부르지 않는다(5단계 검증 🟡)
	 */
	private static final int BATCH = 5;

	/** 집은 잡을 부르는 동안 다른 worker 가 집지 않게 미루는 시간. 등록 한 건의 읽기 한도보다 길다 */
	private static final Duration LEASE = Duration.ofMinutes(2);

	private final StudioResultTransaction transaction;
	private final StudioResultService resultService;
	private final Clock clock;

	public StudioResultRetryWorker(
			StudioResultTransaction transaction, StudioResultService resultService, Clock clock) {
		this.transaction = transaction;
		this.resultService = resultService;
		this.clock = clock;
	}

	/** @return 이번에 다시 시도한 잡 수 */
	public int retryDue() {
		List<JobSnapshot> due = transaction.claimDue(clock.instant(), BATCH, LEASE);
		due.forEach(resultService::register);
		return due.size();
	}
}
