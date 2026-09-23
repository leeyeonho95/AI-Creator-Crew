package com.ssafy.aicc.blockchain.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

/**
 * 가입 보상 40 CREW 의 소급 지급.
 *
 * <p>2026-09-17~09-22 에 listener 가 권한 없는 키로 서명해 지급이 전부 거절됐다
 * (`vote-reward-connection-fix.md`). 그 구간의 요청은 {@code REJECTED} 로 남아 있고
 * <b>스스로 낫지 않는다</b> — 재시도 스케줄러가 없고, 제출 준비는 {@code REQUESTED} 만 받고,
 * 지갑을 다시 연결해도 멱등키가 같아 기존 요청을 되돌려줄 뿐이다.
 *
 * <p><b>세션 보상과 달리 일일 한도를 받지 않는다.</b> {@code claimAccruedReward} 는
 * {@code dailyRewarded} 를 건드리지 않으므로 한 번에 전부 보내도 된다. 한도를 계산하는 쪽은
 * 세션 보상이다.
 *
 * <p>이중 지급은 컨트랙트의 {@code accruedSettled} 가 막는다. 실수로 두 번 돌려도 두 번째는
 * {@code ALREADY_SETTLED} 로 거절되고 그것은 성공과 같은 뜻이다.
 *
 * <p>끝나면 이 클래스는 지운다. 다시 쓸 일이 있다는 것은 같은 사고가 또 났다는 뜻이다.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class AccruedRewardBackfillService {

	private static final Logger log = LoggerFactory.getLogger(AccruedRewardBackfillService.class);

	/** 되살릴 거절 사유. 그 밖의 사유는 다시 보내도 같은 결과다 — §4.3 참조. */
	private static final List<String> RETRYABLE = List.of("VALIDATION_ERROR", "DAILY_CAP_EXCEEDED");

	private final BlockchainRequestRepository requestRepository;
	private final RewardBackfillTransaction backfillTransaction;
	private final AccruedRewardSubmissionService submissionService;

	public AccruedRewardBackfillService(
			BlockchainRequestRepository requestRepository,
			RewardBackfillTransaction backfillTransaction,
			AccruedRewardSubmissionService submissionService
	) {
		this.requestRepository = requestRepository;
		this.backfillTransaction = backfillTransaction;
		this.submissionService = submissionService;
	}

	public RewardBackfillReport run(int limit) {
		List<String> targets = requestRepository.findBackfillCandidates(
				BlockchainRequestType.ACCRUED_REWARD.name(), RETRYABLE, limit);

		log.info("가입 보상 소급 시작 — 대상 {}건", targets.size());

		int submitted = 0;
		int skipped = 0;
		int failed = 0;

		for (String requestId : targets) {
			if (!backfillTransaction.reopen(requestId)) {
				// 고른 뒤 누가 손댔다. 건너뛴다 — 다음 회차에 다시 잡힌다
				log.info("가입 보상 소급 건너뜀 (상태가 이미 바뀌었다) requestId={}", requestId);
				skipped++;
				continue;
			}

			try {
				AccruedRewardSubmission submission = submissionService.submit(requestId);
				if (submission.status() == BlockchainRequestStatus.SUBMITTED) {
					log.info("가입 보상 소급 제출 requestId={} txHash={}",
							requestId, submission.txHash());
					submitted++;
				} else {
					// 제출은 했는데 거절·불명이다. 상태는 이미 기록됐다
					log.warn("가입 보상 소급 실패 requestId={} status={} errorCode={}",
							requestId, submission.status(), submission.errorCode());
					failed++;
				}
			} catch (RuntimeException exception) {
				// 한 건이 터져도 나머지는 보낸다. 되열린 채 남으므로 다음 회차가 다시 집는다
				log.error("가입 보상 소급 중 예외 requestId={}", requestId, exception);
				failed++;
			}
		}

		RewardBackfillReport report = new RewardBackfillReport(
				targets.size(), submitted, skipped, failed);
		log.info("가입 보상 소급 끝 — {}", report);
		return report;
	}
}
