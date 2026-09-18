package com.ssafy.aicc.evaluation.application;

/**
 * 세션 완료 보상 요청 포트. Token 연동 전까지 app의 no-op 어댑터가 구현한다.
 *
 * <p>호출은 DB 커밋 뒤에 한다. `claimId`가 온체인 멱등키이며 `play_sessions.reward_claim_id`에
 * 이미 저장돼 있으므로, 이 호출이 실패해도 나중에 같은 키로 재시도할 수 있다(결정 D16).
 */
public interface RewardPort {

	/**
	 * @param claimId       `reward_claim_id_seq`가 발급한 멱등키
	 * @param completedPairs 이 세션에서 저장된 투표 수
	 * @return 지급 결과. 연동 전에는 보류 사유만 담긴다
	 */
	RewardOutcome requestSessionReward(long claimId, long userId, int completedPairs);

	/**
	 * @param tokensEarned  이번 세션으로 받은 토큰
	 * @param tokenBalance  지급 후 잔액
	 * @param withheldReason 지급이 보류된 이유. 정상 지급이면 null
	 */
	record RewardOutcome(long tokensEarned, long tokenBalance, String withheldReason) {

		public static final String NOT_CONNECTED = "REWARD_NOT_CONNECTED";
		public static final String WALLET_NOT_LINKED = "WALLET_NOT_LINKED";
		public static final String REWARD_PENDING = "REWARD_PENDING";
		public static final String REWARD_FAILED = "REWARD_FAILED";
		public static final String REWARD_STATUS_UNKNOWN = "REWARD_STATUS_UNKNOWN";
		public static final String DAILY_REWARD_CAP_EXCEEDED = "DAILY_REWARD_CAP_EXCEEDED";

		/** Token 연동 전 기본값. */
		public static RewardOutcome notConnected() {
			return new RewardOutcome(0L, 0L, NOT_CONNECTED);
		}

		public static RewardOutcome walletNotLinked() {
			return new RewardOutcome(0L, 0L, WALLET_NOT_LINKED);
		}

		public static RewardOutcome pending() {
			return new RewardOutcome(0L, 0L, REWARD_PENDING);
		}

		public static RewardOutcome failed() {
			return new RewardOutcome(0L, 0L, REWARD_FAILED);
		}

		public static RewardOutcome unknown() {
			return new RewardOutcome(0L, 0L, REWARD_STATUS_UNKNOWN);
		}

		public static RewardOutcome dailyCapExceeded() {
			return new RewardOutcome(0L, 0L, DAILY_REWARD_CAP_EXCEEDED);
		}

		public static RewardOutcome confirmed(int completedPairs) {
			return new RewardOutcome(Math.multiplyExact(completedPairs, 2L), 0L, null);
		}
	}
}
