package com.ssafy.aicc.studio.application;

import java.time.Clock;
import java.time.Instant;
import java.util.OptionalLong;

import org.springframework.stereotype.Service;

import com.ssafy.aicc.studio.repository.StudioGenerateJobRepository;

/**
 * 토큰 잔액 조회(`GET /api/tokens/balance`).
 *
 * <p><b>생성 게이트와 같은 판정을 쓴다.</b> 표시용인 {@code TokenBalanceReader} 는 조회에
 * 실패하면 0을 돌려주는데, 그 값으로 만들기 버튼을 막으면 화면은 「0 T · 부족」이라 하고
 * 서버는 503을 주는 상태가 된다. 스튜디오는 이 값을 보고 버튼을 잠그므로
 * {@link TokenBalancePort} 쪽이 맞다.
 *
 * <p>스튜디오 모듈에 둔다. 홀드 합계가 이 모듈의 것이라 다른 곳에서는 계산할 수 없다.
 */
@Service
public class TokenBalanceQueryService {

	private final TokenBalancePort tokenBalancePort;
	private final StudioGenerateJobRepository jobRepository;
	private final Clock clock;

	public TokenBalanceQueryService(
			TokenBalancePort tokenBalancePort,
			StudioGenerateJobRepository jobRepository,
			Clock clock
	) {
		this.tokenBalancePort = tokenBalancePort;
		this.jobRepository = jobRepository;
		this.clock = clock;
	}

	public TokenBalanceView of(long userId) {
		Instant now = clock.instant();
		OptionalLong balance = tokenBalancePort.balanceOf(userId);
		// 잔액을 몰라도 홀드는 센다. 「모른다 + 3 T 잡혀 있다」가 「모른다」보다 낫다.
		long held = jobRepository.sumActiveHolds(userId, now.minus(StudioGenerateTransaction.HOLD_TTL));
		return new TokenBalanceView(balance, held, now);
	}
}
