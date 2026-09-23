package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestStatus;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

/**
 * 투표 세션 보상의 소급 지급.
 *
 * <p>가입 보상과 갈리는 것은 <b>일일 한도</b> 하나다. {@code claimSessionReward} 는
 * {@code _claimReward} 를 타므로 주소당 하루 상한을 받는다. 한 사람이 며칠치를 몰아 받으면
 * {@code DailyCapExceeded} 로 잘린다.
 *
 * <p><b>한도를 먼저 읽고 들어가는 만큼만 보낸다.</b> 거절될 트랜잭션을 보내지 않으므로
 * 쓸데없는 Attempt 행이 쌓이지 않고, 남은 것은 다음 날 같은 것을 다시 돌리면 이어서 빠진다.
 * 대상이 0건이 되면 끝이다 — 날짜별 계획을 사람이 세우지 않는다.
 *
 * <p><b>세션은 쪼갤 수 없다.</b> 한 청구가 {@code 쌍수 × PAIR_REWARD_RATE} 를 통째로
 * 지급하므로, 남은 예산에 들어가지 않는 세션은 통째로 다음 날로 넘긴다.
 *
 * <p>끝나면 이 클래스는 지운다. `vote-reward-connection-fix.md` §6.6 참조.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class SessionRewardBackfillService {

	private static final Logger log = LoggerFactory.getLogger(SessionRewardBackfillService.class);

	/** 되살릴 거절 사유. 그 밖의 사유는 다시 보내도 같은 결과다 — §4.3 참조. */
	private static final List<String> RETRYABLE = List.of("VALIDATION_ERROR", "DAILY_CAP_EXCEEDED");

	private final BlockchainRequestRepository requestRepository;
	private final RewardBackfillTransaction backfillTransaction;
	private final SessionRewardSubmissionService submissionService;
	private final ChainRpcClient chainRpcClient;
	private final BlockchainProperties properties;

	public SessionRewardBackfillService(
			BlockchainRequestRepository requestRepository,
			RewardBackfillTransaction backfillTransaction,
			SessionRewardSubmissionService submissionService,
			ChainRpcClient chainRpcClient,
			BlockchainProperties properties
	) {
		this.requestRepository = requestRepository;
		this.backfillTransaction = backfillTransaction;
		this.submissionService = submissionService;
		this.chainRpcClient = chainRpcClient;
		this.properties = properties;
	}

	public RewardBackfillReport run(int limit) {
		String tokenAddress = properties.contracts().crewTokenAddress();
		if (tokenAddress == null || tokenAddress.isBlank()) {
			// 한도를 읽을 수 없으면 계획을 세울 수 없다. 추측해서 보내지 않는다
			throw new IllegalStateException("CONTRACT_TOKEN_ADDRESS 가 비어 있어 한도를 읽을 수 없다");
		}

		List<String> candidates = requestRepository.findBackfillCandidates(
				BlockchainRequestType.SESSION_REWARD.name(), RETRYABLE, limit);
		if (candidates.isEmpty()) {
			log.info("세션 보상 소급 — 대상이 없다");
			return new RewardBackfillReport(0, 0, 0, 0);
		}

		long day = chainRpcClient.tokenToday(tokenAddress);
		BigInteger cap = chainRpcClient.tokenDailyRewardCap(tokenAddress);
		BigInteger rate = chainRpcClient.tokenPairRewardRate(tokenAddress);
		log.info("세션 보상 소급 시작 — 대상 {}건 · KST 일자 {} · 한도 {} · 쌍당 {}",
				candidates.size(), day, cap, rate);

		Map<String, List<Target>> byWallet = groupByWallet(candidates, rate);

		int submitted = 0;
		int skipped = 0;
		int failed = 0;
		int deferred = 0;

		for (Map.Entry<String, List<Target>> entry : byWallet.entrySet()) {
			String wallet = entry.getKey();
			BigInteger used = chainRpcClient.tokenDailyRewarded(tokenAddress, wallet, day);
			BigInteger budget = cap.subtract(used);
			log.info("지갑 {} — 오늘 {} 사용, 예산 {}, 대기 {}건",
					wallet, used, budget.max(BigInteger.ZERO), entry.getValue().size());

			for (Target target : entry.getValue()) {
				if (target.amount().compareTo(budget) > 0) {
					// 들어가지 않는다. 쪼갤 수 없으므로 통째로 다음 날로 넘긴다
					deferred++;
					continue;
				}

				if (!backfillTransaction.reopen(target.requestId())) {
					skipped++;
					continue;
				}

				try {
					SessionRewardSubmission submission = submissionService.submit(target.requestId());
					if (submission.status() == BlockchainRequestStatus.SUBMITTED) {
						// 제출한 만큼 예산을 깎는다. 확정을 기다리지 않는다 — 컨트랙트의
						// dailyRewarded 는 트랜잭션이 들어가는 순간 올라간다
						budget = budget.subtract(target.amount());
						log.info("세션 보상 소급 제출 requestId={} txHash={} 남은예산={}",
								target.requestId(), submission.txHash(), budget);
						submitted++;
					} else {
						log.warn("세션 보상 소급 실패 requestId={} status={} errorCode={}",
								target.requestId(), submission.status(), submission.errorCode());
						failed++;
					}
				} catch (RuntimeException exception) {
					log.error("세션 보상 소급 중 예외 requestId={}", target.requestId(), exception);
					failed++;
				}
			}
		}

		if (deferred > 0) {
			log.info("오늘 한도에 들어가지 않아 미룬 것 {}건 — 내일 다시 돌린다", deferred);
		}
		RewardBackfillReport report = new RewardBackfillReport(
				candidates.size(), submitted, skipped + deferred, failed);
		log.info("세션 보상 소급 끝 — {}", report);
		return report;
	}

	/**
	 * 지갑별로 묶는다. 한도가 주소 단위라 그 단위로 예산을 세야 한다.
	 *
	 * <p>{@code LinkedHashMap} 이라 조회 순서(오래된 것 먼저)가 유지된다 — 밀린 지 오래된 것이
	 * 먼저 빠진다.
	 */
	private Map<String, List<Target>> groupByWallet(List<String> requestIds, BigInteger rate) {
		Map<String, List<Target>> byWallet = new LinkedHashMap<>();
		for (String requestId : requestIds) {
			BlockchainRequest request = requestRepository.findByRequestId(requestId).orElse(null);
			if (request == null) {
				continue;
			}
			SessionRewardPayload payload = SessionRewardPayload.verify(request);
			BigInteger amount = rate.multiply(BigInteger.valueOf(payload.completedPairs()));
			byWallet.computeIfAbsent(payload.walletAddress(), key -> new ArrayList<>())
					.add(new Target(requestId, amount));
		}
		return byWallet;
	}

	private record Target(String requestId, BigInteger amount) {
	}
}
