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
	 * 제재 등으로 이 청구를 <b>보내지 않기로 했다</b>는 것을 남긴다. 원격 구현은 이것을 적어 두어야
	 * 나중에 재전송 worker 가 제재 중 끝난 세션을 보상하지 않는다. 기본은 아무것도 하지 않는다.
	 */
	default void withheld(long claimId) {
	}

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
		public static final String REWARD_SANCTIONED = "REWARD_SANCTIONED";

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

		/**
		 * 제재로 지급을 보류한다(QLT-05).
		 *
		 * <p>화면은 모르는 사유를 「이번에는 토큰이 지급되지 않았습니다」로 떨어뜨린다. 어뷰징
		 * 판정을 당사자에게 자세히 알려 주면 기준을 맞춰 피해 가므로 그 편이 낫다.
		 */
		public static RewardOutcome sanctioned() {
			return new RewardOutcome(0L, 0L, REWARD_SANCTIONED);
		}

		public static RewardOutcome dailyCapExceeded() {
			return new RewardOutcome(0L, 0L, DAILY_REWARD_CAP_EXCEEDED);
		}

		/**
		 * 투표 세션 확정. <b>쌍 수를 받아 단가를 곱한다</b> — 컨트랙트가 쌍당 2 T 로 계산하므로
		 * 여기서도 같은 식을 쓴다.
		 */
		public static RewardOutcome confirmed(int completedPairs) {
			return new RewardOutcome(Math.multiplyExact(completedPairs, 2L), 0L, null);
		}

		/**
		 * 금액이 오프체인에서 이미 정해진 보상의 확정. 안목 게임이 그렇다 — 난이도별 단가
		 * 2·5·9 T 를 합산한 값을 들고 오므로 <b>곱하지 않고 그대로 싣는다.</b>
		 *
		 * <p>{@link #confirmed(int)} 를 재사용하면 안 된다. 인자 타입이 맞아 컴파일은 통과하는데
		 * 금액만 두 배가 된다.
		 */
		public static RewardOutcome confirmedTokens(long tokens) {
			return new RewardOutcome(tokens, 0L, null);
		}
	}
}
