package com.ssafy.aicc.evaluation.game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import com.ssafy.aicc.evaluation.application.RewardPort.RewardOutcome;

/**
 * 기록과 지급을 한 자리에서 흉내 낸다. 같은 판을 두 번 넣으면 같은 키를 주는 성질까지 따라간다 —
 * 그게 토큰이 두 번 나가는 것을 막는 장치라 테스트가 확인해야 한다.
 */
class FakeRewardLedger implements FinishedGamePort, GameRewardPort {

	record Grant(long claimId, long userId, int tokens) {
	}

	private final AtomicLong sequence = new AtomicLong(1_000L);
	private final Map<String, Long> claimIdByGame = new HashMap<>();
	final List<Grant> grants = new ArrayList<>();
	/** 제재로 보류된 청구 번호 */
	final List<Long> withheld = new ArrayList<>();

	/** 지급이 터지는 상황을 재현할 때 켠다. */
	boolean grantThrows = false;

	@Override
	public long record(GameSessionState finished) {
		return claimIdByGame.computeIfAbsent(finished.gameId(), key -> sequence.incrementAndGet());
	}

	@Override
	public RewardOutcome grant(long claimId, long userId, int tokens) {
		if (grantThrows) {
			throw new IllegalStateException("체인이 안 받는다");
		}
		grants.add(new Grant(claimId, userId, tokens));
		return RewardOutcome.notConnected();
	}

	@Override
	public void withheld(long claimId) {
		withheld.add(claimId);
	}

	int recorded() {
		return claimIdByGame.size();
	}
}
