package com.ssafy.aicc.studio.application;

import java.time.Instant;
import java.util.OptionalLong;

/**
 * 화면이 「지금 만들 수 있는가」를 판단하는 데 필요한 값 묶음.
 *
 * <p><b>비어 있는 {@code balance} 는 0이 아니라 「모른다」다.</b> 체인 미연동·지갑 미연결·
 * 주소 미설정이 여기 해당한다({@link TokenBalancePort}). 화면이 둘을 갈라 그려야 한다 —
 * 지갑을 연결하지 않은 사람에게 「0 T · 토큰 부족」이라고 하면 투표하러 보내게 되는데,
 * 정작 필요한 것은 지갑 연결이다.
 *
 * <p>RPC 장애는 여기까지 오지 않는다. {@code ChainTokenBalanceAdapter} 가 503으로 올린다.
 *
 * @param balance 온체인 {@code balanceOf}. 모르면 비어 있다
 * @param held    생성 중 잡아둔 합계. 홀드는 {@code HOLD_TTL} 이 지나면 스스로 풀린다
 * @param asOf    조회 시각. 체인 값이라 캐시하지 않는다는 것을 화면에 알리는 용도다
 */
public record TokenBalanceView(OptionalLong balance, long held, Instant asOf) {

	/**
	 * 지금 쓸 수 있는 금액. {@code StudioGenerateTransaction} 의 가용 잔액과 같은 계산이다.
	 *
	 * <p>음수는 0으로 내린다. 홀드가 잔액보다 큰 경우는 소각 확정 전에 지갑에서 직접
	 * 전송했을 때 생기는데, 「-3 T」를 그려서 좋을 것이 없다.
	 */
	public OptionalLong available() {
		if (balance.isEmpty()) {
			return OptionalLong.empty();
		}
		return OptionalLong.of(Math.max(0L, balance.getAsLong() - held));
	}
}
