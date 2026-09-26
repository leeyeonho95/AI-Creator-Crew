package com.ssafy.aicc.common.composition;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * 토큰 내역 한 조각(결정 #37, {@code docs/features/msa-composition-api.md} §2.2). 거래의 주인 서비스가 자기 몫을 이 모양으로 준다.
 *
 * <p>{@code entries} 는 필터에 맞는 행 가운데 {@link #ORDER} 로 앞에서 {@code limit} 개다. 조립하는 쪽이 여러 조각을 같은
 * 순서로 다시 세우므로, SQL 도 id 를 바이트 순서({@code COLLATE "C"})로 비교해야 한다.
 *
 * @param earned 필터와 무관한 이 조각의 받은 합(양수 금액 합)
 * @param spent  필터와 무관한 이 조각의 쓴 합(음수 금액 합의 절댓값)
 * @param total  필터에 맞는 행 수
 */
public record WalletEntrySlice(List<Entry> entries, long earned, long spent, long total, int limit) {

	/** 한 번에 받는 앞 행 수의 상한. 조립 쪽의 {@code page × size} 가 이것을 넘을 수 없다 */
	public static final int MAX_LIMIT = 1000;

	/** 최신순, 같은 시각이면 id 역순(UTF-16 단위 비교 — ASCII id 에서는 {@code COLLATE "C"} 와 같다) */
	public static final Comparator<Entry> ORDER = Comparator.comparing(Entry::at).reversed()
			.thenComparing(Entry::id, Comparator.reverseOrder());

	/**
	 * @param amount    받으면 양수, 쓰면 음수
	 * @param txHash    주인 서비스가 아는 거래 해시. 없으면 null
	 * @param requestId Blockchain 요청 id(투표·게임 보상). 해시를 따로 찾을 때 쓴다
	 */
	public record Entry(String id, String reason, long amount, Instant at, String txHash, String requestId) {
	}

	public static boolean validLimit(int limit) {
		return limit >= 1 && limit <= MAX_LIMIT;
	}
}
